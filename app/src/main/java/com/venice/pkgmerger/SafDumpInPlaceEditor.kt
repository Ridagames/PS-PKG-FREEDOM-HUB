package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Éditeur direct d'un dump PS4/PS5 sélectionné comme arbre SAF.
 * Il refuse les dossiers ordinaires et ne fabrique jamais de PKG ou de copie du dump.
 */
internal class SafDumpInPlaceEditor(context: Context, treeUri: Uri) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val root = DocumentFile.fromTreeUri(app, treeUri)
        ?: throw IOException("Arbre du dump inaccessible")

    enum class Platform { PS4, PS5 }

    fun validateDump(): Platform {
        if (!root.isDirectory) throw IOException("La source sélectionnée n'est pas un dump")
        val sceSys = root.findFile("sce_sys")
        val eboot = root.findFile("eboot.bin")
        if (sceSys?.isDirectory != true || eboot?.isFile != true) {
            throw IOException("Dump refusé : sce_sys/ ou eboot.bin manquant")
        }
        if (eboot.length() <= 0L) throw IOException("Dump refusé : eboot.bin est vide")
        val ps5Param = sceSys.findFile("param.json")
        val ps4Param = sceSys.findFile("param.sfo")
        if (ps4Param?.isFile == true) {
            validateParamSfo(ps4Param.uri)
            return Platform.PS4
        }
        if (ps5Param?.isFile == true) {
            val jsonBytes = readUriBounded(ps5Param.uri, 1024 * 1024)
            val json = try { org.json.JSONObject(String(jsonBytes, Charsets.UTF_8)) }
                catch (_: Exception) { throw IOException("Dump PS5 refusé : param.json invalide") }
            if (json.length() == 0) throw IOException("Dump PS5 refusé : param.json vide")
            return Platform.PS5
        }
        throw IOException("Dump refusé : sce_sys/param.json ou param.sfo manquant")
    }

    fun addFile(relativePath: String, replacementUri: Uri, mimeType: String? = null) {
        validateDump()
        val createdParents = ArrayList<DocumentFile>()
        try {
            val (parent, name) = parentAndName(relativePath, createParents = true, createdParents = createdParents)
            if (parent.findFile(name) != null) throw IOException("Un fichier existe déjà à cet emplacement")
            val type = mimeType?.takeIf { it.isNotBlank() } ?: mimeFromName(name)
            val created = parent.createFile(type, name)
                ?: throw IOException("Le fournisseur SAF refuse la création du fichier dans le dump")
            try {
                copyIntoExisting(created.uri, replacementUri)
            } catch (failure: Exception) {
                created.delete()
                throw failure
            }
        } catch (failure: Exception) {
            createdParents.asReversed().forEach { directory ->
                try { if (directory.listFiles().isEmpty()) directory.delete() } catch (_: Exception) { }
            }
            throw failure
        }
    }

    fun replaceFile(relativePath: String, replacementUri: Uri) {
        validateDump()
        val (parent, name) = parentAndName(relativePath, createParents = false)
        val target = parent.findFile(name)
            ?: throw IOException("Le fichier à remplacer n'existe pas dans le dump")
        if (!target.isFile) throw IOException("La cible n'est pas un fichier")
        if (target.uri == replacementUri) throw IOException("Le fichier source et la cible sont identiques")
        val replacement = readReplacementBounded(replacementUri)
        val original = readUriBounded(target.uri, MAX_REPLACE_BYTES)
        try {
            writeUriDirect(target.uri, replacement)
            val verified = readUriBounded(target.uri, MAX_REPLACE_BYTES)
            if (!verified.contentEquals(replacement)) throw IOException("Vérification après écriture du dump échouée")
        } catch (failure: Exception) {
            try {
                writeUriDirect(target.uri, original)
                val restored = readUriBounded(target.uri, MAX_REPLACE_BYTES)
                if (!restored.contentEquals(original)) throw IOException("Vérification de restauration échouée")
            } catch (rollback: Exception) {
                throw IOException("Échec du remplacement direct et de la restauration : ${failure.message} ; ${rollback.message}", failure)
            }
            throw IOException("Remplacement direct annulé ; fichier original restauré : ${failure.message}", failure)
        }
    }

    fun deleteEntry(relativePath: String) {
        validateDump()
        val normalized = normalize(relativePath)
        val protectedPath = normalized.lowercase(Locale.ROOT)
        if (protectedPath == "eboot.bin" || protectedPath == "sce_sys" ||
            protectedPath == "sce_sys/param.json" || protectedPath == "sce_sys/param.sfo") {
            throw IOException("Suppression refusée : élément indispensable à l'identification du dump")
        }
        val (parent, name) = parentAndName(normalized, createParents = false)
        val target = parent.findFile(name) ?: throw IOException("Entrée introuvable dans le dump")
        if (target.isDirectory && target.listFiles().isNotEmpty()) {
            throw IOException("Suppression d'un dossier non vide refusée : supprime d'abord son contenu explicitement")
        }
        if (!target.delete()) throw IOException("Le fournisseur SAF refuse la suppression directe")
    }

    private fun validateParamSfo(uri: Uri) {
        val bytes = readUriBounded(uri, 1024 * 1024)
        if (bytes.size < 20 || !bytes.copyOfRange(0, 4).contentEquals(byteArrayOf(0x00, 0x50, 0x53, 0x46))) {
            throw IOException("Dump PS4 refusé : en-tête param.sfo invalide")
        }
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val keyTable = data.getInt(8).toLong() and 0xffffffffL
        val dataTable = data.getInt(12).toLong() and 0xffffffffL
        val count = data.getInt(16).toLong() and 0xffffffffL
        val entriesEnd = try { Math.addExact(20L, Math.multiplyExact(count, 16L)) }
            catch (_: ArithmeticException) { throw IOException("Dump PS4 refusé : table param.sfo débordante") }
        if (count == 0L || count > 4096L || entriesEnd > keyTable ||
            keyTable >= dataTable || dataTable > bytes.size.toLong()) {
            throw IOException("Dump PS4 refusé : offsets ou nombre d'entrées param.sfo invalides")
        }
        val keyTableLength = dataTable - keyTable
        for (index in 0 until count.toInt()) {
            val entry = 20 + index * 16
            val keyOffset = data.getShort(entry).toInt() and 0xffff
            val valueLength = data.getInt(entry + 4).toLong() and 0xffffffffL
            val valueMaxLength = data.getInt(entry + 8).toLong() and 0xffffffffL
            val valueOffset = data.getInt(entry + 12).toLong() and 0xffffffffL
            val absoluteValueOffset = try { Math.addExact(dataTable, valueOffset) }
                catch (_: ArithmeticException) { throw IOException("Dump PS4 refusé : offset de valeur param.sfo débordant") }
            if (keyOffset.toLong() >= keyTableLength ||
                absoluteValueOffset > bytes.size.toLong() ||
                valueLength > valueMaxLength ||
                valueMaxLength > bytes.size.toLong() - absoluteValueOffset) {
                throw IOException("Dump PS4 refusé : entrée param.sfo hors limites")
            }
            val keyStart = keyTable.toInt() + keyOffset
            var terminator = keyStart
            val keyEnd = dataTable.toInt()
            while (terminator < keyEnd && bytes[terminator] != 0.toByte()) terminator++
            if (terminator == keyStart || terminator == keyEnd) {
                throw IOException("Dump PS4 refusé : clé param.sfo invalide")
            }
        }
    }

    private fun readPrefix(uri: Uri, length: Int): ByteArray {
        val input = resolver.openInputStream(uri) ?: throw IOException("Lecture du fichier de validation impossible")
        input.use { stream ->
            val bytes = ByteArray(length)
            var done = 0
            while (done < length) {
                val count = stream.read(bytes, done, length - done)
                if (count < 0) throw IOException("Fichier de validation tronqué")
                done += count
            }
            return bytes
        }
    }

    private fun readUriBounded(uri: Uri, maxBytes: Int): ByteArray {
        val input = resolver.openInputStream(uri) ?: throw IOException("Fichier inaccessible pour vérification")
        input.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                if (output.size() + count > maxBytes) throw IOException("Fichier supérieur à la limite de sécurité autorisée")
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        }
    }

    private fun writeUriDirect(uri: Uri, bytes: ByteArray) {
        val output = resolver.openOutputStream(uri, "wt")
            ?: throw IOException("Le fournisseur SAF refuse l'écriture directe dans cette entrée")
        output.use { stream -> stream.write(bytes); stream.flush() }
    }

    private fun readReplacementBounded(uri: Uri): ByteArray {
        val input = resolver.openInputStream(uri) ?: throw IOException("Fichier de remplacement inaccessible")
        input.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                if (output.size() + count > MAX_REPLACE_BYTES) {
                    throw IOException("Remplacement supérieur à 32 Mio : aucune modification effectuée")
                }
                output.write(buffer, 0, count)
            }
            if (output.size() == 0) throw IOException("Le fichier de remplacement est vide")
            return output.toByteArray()
        }
    }

    private fun copyIntoExisting(target: Uri, input: Uri) {
        val source = resolver.openInputStream(input)
            ?: throw IOException("Fichier de remplacement inaccessible")
        val output = resolver.openOutputStream(target, "wt")
            ?: throw IOException("Le fournisseur SAF n'autorise pas l'écriture directe dans cette entrée")
        source.use { inputStream ->
            output.use { outputStream ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = inputStream.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_REPLACE_BYTES) {
                        throw IOException("Fichier supérieur à 32 Mio : ajout refusé")
                    }
                    outputStream.write(buffer, 0, count)
                }
                if (total == 0L) throw IOException("Le fichier à ajouter est vide")
                outputStream.flush()
            }
        }
    }

    private fun parentAndName(path: String, createParents: Boolean, createdParents: MutableList<DocumentFile>? = null): Pair<DocumentFile, String> {
        val normalized = normalize(path)
        val parts = normalized.split('/')
        var current = root
        for (part in parts.dropLast(1)) {
            var next = current.findFile(part)
            if (next == null && createParents) {
                next = current.createDirectory(part)
                if (next != null) createdParents?.add(next)
            }
            if (next?.isDirectory != true) throw IOException("Dossier parent absent ou inaccessible : $part")
            current = next
        }
        return current to parts.last()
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
        val extension = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: "application/octet-stream"
    }

    private companion object {
        const val MAX_REPLACE_BYTES = 32 * 1024 * 1024
    }
}
