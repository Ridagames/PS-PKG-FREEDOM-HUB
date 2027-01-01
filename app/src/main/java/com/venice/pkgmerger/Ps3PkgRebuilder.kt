package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * PS3 NPDRM debug/homebrew PKG rebuild. Retail PKGs are refused because changing
 * their signed item table/content without Sony signing material invalidates them.
 */
internal class Ps3PkgRebuilder(private val context: Context) {
    private data class Header(
        val revision: Int, val type: Int, val metaOffset: Long, val metaCount: Int,
        val headerSize: Int, val itemCount: Int, val totalSize: Long, val dataOffset: Long,
        val dataSize: Long, val qa: ByteArray
    )
    private data class Item(
        val path: String, val flags: Int, val size: Long, val offset: Long = 0L,
        val added: Uri? = null, val directory: Boolean = false
    )

    private lateinit var sourceHeader: Header

    fun rebuild(source: Uri, output: Uri, editsJson: String, addedFiles: Map<String,Uri>,
                progress: (String, Long, Long) -> Unit): String {
        val pfd = context.contentResolver.openFileDescriptor(source, "r")
            ?: throw IOException("Impossible d'ouvrir le PKG PS3 source.")
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).channel.use { channel ->
                val rawHeader = readAt(channel, 0L, 0x80)
                val h = parseHeader(rawHeader)
                sourceHeader = h
                if (h.revision != 0) throw IOException(
                    "Ce PKG PS3 est un NPDRM retail signé. Sa reconstruction exige une signature Sony valide. " +
                    "Aucune modification n'a été appliquée au PKG original."
                )
                if (h.type != 1 || h.metaOffset != 0xC0L || h.metaCount !in 1..1024 ||
                    h.headerSize !in 0x80..(4 * 1024 * 1024) || h.itemCount !in 1..500000 ||
                    h.dataOffset < 0L || h.dataSize < 0L || h.totalSize <= 0L ||
                    h.dataOffset != h.metaOffset + h.headerSize.toLong() ||
                    h.dataOffset > channel.size() || h.dataSize > channel.size() - h.dataOffset ||
                    h.totalSize != h.dataOffset + h.dataSize + 0x60L ||
                    h.totalSize > channel.size()) {
                    throw IOException("Structure NPDRM PS3 non prise en charge ou en-tête incohérent.")
                }
                val metaLength = h.headerSize
                if (metaLength < 0x80 || metaLength > 4 * 1024 * 1024) throw IOException("Métadonnées PS3 hors limites.")
                val metaBlob = readAt(channel, h.metaOffset, metaLength)
                val meta = metaBlob.copyOfRange(0, metaBlob.size - 0x40)
                val original = readItems(channel, h)
                val items = applyEdits(original, JSONArray(editsJson), addedFiles)
                if (items.isEmpty()) throw IOException("Le PKG reconstruit ne peut pas être vide.")
                val (table, dataSize) = makeTable(items)
                val totalSize = Math.addExact(Math.addExact(h.dataOffset, dataSize), 0x60L)
                val patchedMeta = patchMeta(meta, h, totalSize, dataSize)
                val qaHeader = rawHeader.copyOf()
                putInt(qaHeader, 20, items.size)
                putLong(qaHeader, 24, totalSize)
                putLong(qaHeader, 40, dataSize)
                qaHeader.fill(0, 0x30, 0x80)

                val qa = MessageDigest.getInstance("SHA-1")
                val qaTotal = items.sumOf { if (it.directory) 0L else it.size }.coerceAtLeast(1L)
                var qaDone = 0L
                for (item in items) {
                    if (item.directory) continue
                    streamItem(item, channel) { bytes, count ->
                        qa.update(bytes, 0, count)
                        qaDone += count
                        progress("Calcul du contrôle QA PS3", qaDone, qaTotal)
                    }
                }
                qa.update(qaHeader)
                qa.update(table)
                val qaKey = qa.digest().copyOfRange(0, 16)

                val finalHeader = rawHeader.copyOf()
                putInt(finalHeader, 20, items.size)
                putLong(finalHeader, 24, totalSize)
                putLong(finalHeader, 40, dataSize)
                System.arraycopy(qaKey, 0, finalHeader, 0x60, 16)
                val (headerDigest, metaDigest) = debugDigestBlocks(finalHeader, patchedMeta)
                val out = context.contentResolver.openOutputStream(output, "wt")
                    ?: throw IOException("Impossible de créer le nouveau PKG PS3.")
                out.use { stream ->
                    val packageHash = MessageDigest.getInstance("SHA-1")
                    fun emit(bytes: ByteArray) { stream.write(bytes); packageHash.update(bytes) }
                    emit(finalHeader)
                    emit(headerDigest)
                    emit(patchedMeta)
                    emit(metaDigest)
                    var streamPosition = 0L
                    emit(cryptDebug(table, qaKey, streamPosition))
                    streamPosition += table.size
                    var written = 0L
                    val writeTotal = items.sumOf { if (it.directory) 0L else align16(it.size) }.coerceAtLeast(1L)
                    for (item in items) {
                        if (item.directory) continue
                        var pending = ByteArray(0)
                        streamItem(item, channel) { bytes, count ->
                            val joined = ByteArray(pending.size + count)
                            System.arraycopy(pending, 0, joined, 0, pending.size)
                            System.arraycopy(bytes, 0, joined, pending.size, count)
                            val complete = joined.size / 16 * 16
                            if (complete > 0) {
                                val block = joined.copyOfRange(0, complete)
                                emit(cryptDebug(block, qaKey, streamPosition))
                                streamPosition += block.size
                            }
                            pending = joined.copyOfRange(complete, joined.size)
                            written += count
                            progress("Reconstruction du PKG PS3", written, writeTotal)
                        }
                        if (pending.isNotEmpty()) {
                            val padded = pending.copyOf(align16(pending.size.toLong()).toInt())
                            emit(cryptDebug(padded, qaKey, streamPosition))
                            streamPosition += padded.size
                        }
                    }
                    if (streamPosition != dataSize) throw IOException("Disposition interne PS3 incohérente.")
                    emit(ByteArray(0x40))
                    stream.write(packageHash.digest())
                    stream.write(ByteArray(12))
                    stream.flush()
                }
                verifyOutput(output, finalHeader, headerDigest, patchedMeta, metaDigest,
                    table, qaKey, h.dataOffset, totalSize, items, channel)
                val result = DocumentFile.fromSingleUri(context, output)
                    ?: throw IOException("Le nouveau PKG PS3 est introuvable.")
                val reportedLength = result.length()
                if (!result.isFile || (reportedLength > 0L && reportedLength != totalSize)) {
                    throw IOException("Le nouveau PKG PS3 n'est pas un fichier valide ou sa taille est incohérente.")
                }
                progress("Vérification terminée", 1L, 1L)
                return "OK: Nouveau PKG PS3 DEBUG créé et vérifié : ${items.size} entrées, ${totalSize} octets. Original conservé."
        }
    }

    private fun verifyOutput(
        output: Uri, header: ByteArray, headerDigest: ByteArray, meta: ByteArray,
        metaDigest: ByteArray, table: ByteArray, qaKey: ByteArray, dataOffset: Long,
        totalSize: Long, items: List<Item>, sourceChannel: FileChannel
    ) {
        val pfd = context.contentResolver.openFileDescriptor(output, "r")
            ?: throw IOException("Impossible de relire le PKG PS3 reconstruit.")
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).channel.use { channel ->
                if (channel.size() != totalSize) throw IOException("Taille du PKG reconstruit incorrecte.")
                if (!readAt(channel, 0L, header.size).contentEquals(header))
                    throw IOException("En-tête du PKG reconstruit différent de celui attendu.")
                if (!readAt(channel, 0x80L, headerDigest.size).contentEquals(headerDigest))
                    throw IOException("Bloc de contrôle de l'en-tête PS3 invalide.")
                if (!readAt(channel, 0xC0L, meta.size).contentEquals(meta))
                    throw IOException("Métadonnées du PKG reconstruit différentes de celles attendues.")
                if (!readAt(channel, 0xC0L + meta.size, metaDigest.size).contentEquals(metaDigest))
                    throw IOException("Bloc de contrôle des métadonnées PS3 invalide.")
                val encryptedTableSize = align16(table.size.toLong()).toInt()
                val decryptedTable = cryptDebug(readAt(channel, dataOffset, encryptedTableSize), qaKey, 0L)
                if (!decryptedTable.copyOfRange(0, table.size).contentEquals(table))
                    throw IOException("La table des fichiers du PKG reconstruit ne passe pas la vérification.")
                val records = ByteBuffer.wrap(decryptedTable).order(ByteOrder.BIG_ENDIAN)
                val qaCheck = MessageDigest.getInstance("SHA-1")
                items.forEachIndexed { index, item ->
                    if (item.directory) return@forEachIndexed
                    val recordOffset = index * 0x20
                    val fileOffset = records.getLong(recordOffset + 8)
                    val fileSize = records.getLong(recordOffset + 16)
                    if (fileSize != item.size || fileOffset < table.size.toLong() ||
                        fileOffset > totalSize - dataOffset - 0x60L || fileSize > totalSize - dataOffset - 0x60L - fileOffset) {
                        throw IOException("Disposition du fichier PS3 reconstruite invalide : ${item.path}")
                    }
                    val sourceHash = MessageDigest.getInstance("SHA-256")
                    streamItem(item, sourceChannel) { bytes, count -> sourceHash.update(bytes, 0, count) }
                    val rebuiltHash = MessageDigest.getInstance("SHA-256")
                    var copied = 0L
                    while (copied < fileSize) {
                        val count = minOf(512L * 1024L, fileSize - copied).toInt()
                        val encryptedCount = align16(count.toLong()).toInt()
                        val encrypted = readAt(channel, dataOffset + fileOffset + copied, encryptedCount)
                        val plain = cryptDebug(encrypted, qaKey, fileOffset + copied)
                        rebuiltHash.update(plain, 0, count)
                        qaCheck.update(plain, 0, count)
                        copied += count
                    }
                    if (!sourceHash.digest().contentEquals(rebuiltHash.digest()))
                        throw IOException("Vérification du contenu échouée pour : ${item.path}")
                }
                val qaHeader = header.copyOf().apply { fill(0, 0x30, 0x80) }
                qaCheck.update(qaHeader)
                qaCheck.update(table)
                if (!qaCheck.digest().copyOfRange(0, 16).contentEquals(qaKey))
                    throw IOException("Le contrôle QA NPDRM du PKG reconstruit est invalide.")
                val digestOffset = totalSize - 0x20L
                if (digestOffset < dataOffset) throw IOException("Pied de PKG PS3 invalide.")
                val packageHash = MessageDigest.getInstance("SHA-1")
                var position = 0L
                while (position < digestOffset) {
                    val count = minOf(512L * 1024L, digestOffset - position).toInt()
                    packageHash.update(readAt(channel, position, count))
                    position += count
                }
                val footer = readAt(channel, digestOffset, 0x20)
                if (!packageHash.digest().contentEquals(footer.copyOfRange(0, 20)) ||
                    footer.copyOfRange(20, 32).any { it.toInt() != 0 }) {
                    throw IOException("La somme SHA-1 du PKG reconstruit est invalide.")
                }
        }
    }

    private fun parseHeader(raw: ByteArray): Header {
        if (raw.size != 0x80 || !raw.copyOfRange(0, 4).contentEquals(
                byteArrayOf(0x7f, 0x50, 0x4b, 0x47))) throw IOException("Signature PS3 PKG invalide.")
        val b = ByteBuffer.wrap(raw).order(ByteOrder.BIG_ENDIAN)
        return Header(b.getShort(4).toInt() and 0xffff, b.getShort(6).toInt() and 0xffff,
            b.getInt(8).toLong() and 0xffffffffL, b.getInt(12), b.getInt(16),
            b.getInt(20), b.getLong(24), b.getLong(32), b.getLong(40),
            raw.copyOfRange(0x60, 0x70))
    }

    private fun readItems(channel: FileChannel, h: Header): MutableList<Item> {
        val tableLength = Math.multiplyExact(h.itemCount.toLong(), 0x20L)
        if (tableLength > 64L * 1024 * 1024) throw IOException("Table PS3 trop volumineuse.")
        val table = decryptRegion(channel, h, 0L, tableLength.toInt())
        val b = ByteBuffer.wrap(table).order(ByteOrder.BIG_ENDIAN)
        val items = mutableListOf<Item>()
        repeat(h.itemCount) { index ->
            val at = index * 0x20
            val nameOffset = b.getInt(at).toLong() and 0xffffffffL
            val nameLength = b.getInt(at + 4)
            val fileOffset = b.getLong(at + 8)
            val fileSize = b.getLong(at + 16)
            val flags = b.getInt(at + 24)
            if (nameLength !in 1..4096 || nameOffset < tableLength || nameOffset > h.dataSize ||
                nameLength.toLong() > h.dataSize - nameOffset || fileOffset < 0L ||
                fileOffset > h.dataSize || fileSize < 0L || fileSize > h.dataSize - fileOffset) {
                throw IOException("Entrée PS3 invalide : $index")
            }
            val name = decryptRegion(channel, h, nameOffset, nameLength)
                .toString(Charsets.UTF_8).trimEnd('\u0000').replace('\\', '/').trim('/')
            validatePath(name)
            val directory = (flags and 0x04) != 0
            items.add(Item(name, flags, if (directory) 0L else fileSize, fileOffset, directory = directory))
        }
        return items
    }

    private fun applyEdits(original: List<Item>, edits: JSONArray, addedFiles: Map<String,Uri>): List<Item> {
        val result = original.toMutableList()
        val payloadsUsed = HashSet<String>()
        for (i in 0 until edits.length()) {
            val edit = edits.optJSONObject(i) ?: throw IOException("Modification PS3 invalide.")
            val op = edit.optString("op")
            val path = edit.optString(if (op == "delete") "path" else "to").replace('\\', '/').trim('/')
            validatePath(path)
            var ancestor = ""
            val components = path.split('/')
            for (component in components.dropLast(1)) {
                ancestor = if (ancestor.isEmpty()) component else "$ancestor/$component"
                if (result.any { it.path == ancestor && !it.directory }) {
                    throw IOException("Un fichier empêche la création du chemin PS3 : $ancestor")
                }
            }
            when (op) {
                "delete" -> {
                    val before = result.size
                    result.removeAll { it.path == path || it.path.startsWith("$path/") }
                    if (before == result.size) throw IOException("Chemin PS3 introuvable : $path")
                }
                "mkdir" -> {
                    if (result.any { it.path == path }) throw IOException("Ce chemin existe déjà : $path")
                    result.add(Item(path, 0x80000004.toInt(), 0L, directory = true))
                }
                "add", "replace" -> {
                    val payloadKey=edit.optString("from").ifBlank {
                        if(addedFiles.size==1) addedFiles.keys.first() else ""
                    }
                    val addUri=addedFiles[payloadKey]
                        ?: throw IOException("Fichier à ajouter/remplacer manquant pour $path.")
                    if(!payloadsUsed.add(payloadKey)) throw IOException("Un même fichier source est utilisé plusieurs fois : $payloadKey")
                    val size = uriSize(addUri)
                    if (size < 0L) throw IOException("Taille du fichier ajouté inconnue.")
                    val index = result.indexOfFirst { it.path == path }
                    if (op == "replace" && (index < 0 || result[index].directory)) throw IOException("Fichier à remplacer introuvable : $path")
                    if (op == "add" && index >= 0) throw IOException("Un élément existe déjà : $path")
                    val flags = if (index >= 0) result[index].flags else 0x80000003.toInt()
                    val replacement = Item(path, flags, size, added = addUri)
                    if (index >= 0) result[index] = replacement else result.add(replacement)
                }
                else -> throw IOException("Opération PS3 inconnue : $op")
            }
        }
        return result
    }

    private fun makeTable(items: List<Item>): Pair<ByteArray, Long> {
        val recordsLength = Math.multiplyExact(items.size.toLong(), 0x20L)
        val names = items.map { item ->
            val bytes = item.path.toByteArray(Charsets.UTF_8)
            if (bytes.size !in 1..4096) throw IOException("Nom PS3 trop long.")
            bytes
        }
        var namesLength = 0L
        for (bytes in names) namesLength = Math.addExact(namesLength, align16(bytes.size.toLong()))
        // The encrypted index (records + names) is an in-memory table; file payload
        // offsets and total package data may legitimately exceed 2 GiB.
        val indexLength = Math.addExact(recordsLength, namesLength)
        if (indexLength > 64L * 1024 * 1024) {
            throw IOException("Index PS3 trop volumineux (plus de 64 Mio de métadonnées).")
        }
        val nameOffsets = LongArray(items.size)
        var namesPosition = recordsLength
        names.forEachIndexed { index, bytes ->
            nameOffsets[index] = namesPosition
            namesPosition = Math.addExact(namesPosition, align16(bytes.size.toLong()))
        }
        var position = indexLength
        val fileOffsets = LongArray(items.size)
        items.forEachIndexed { index, item ->
            fileOffsets[index] = position
            if (!item.directory) position = Math.addExact(position, align16(item.size))
        }
        val records = ByteBuffer.allocate(Math.toIntExact(recordsLength)).order(ByteOrder.BIG_ENDIAN)
        items.forEachIndexed { index, item ->
            records.putInt(Math.toIntExact(nameOffsets[index]))
            records.putInt(names[index].size)
            records.putLong(fileOffsets[index])
            records.putLong(if (item.directory) 0L else item.size)
            records.putInt(item.flags)
            records.putInt(0)
        }
        val table = ByteArrayOutputStream(Math.toIntExact(indexLength))
        table.write(records.array())
        names.forEach { bytes ->
            table.write(bytes)
            repeat((align16(bytes.size.toLong()) - bytes.size).toInt()) { table.write(0) }
        }
        return table.toByteArray() to position
    }

    private fun patchMeta(meta: ByteArray, h: Header, total: Long, data: Long): ByteArray {
        val copy = meta.copyOf()
        var pos = 0
        repeat(h.metaCount.coerceIn(0, 1024)) {
            if (pos + 8 > copy.size) throw IOException("Métadonnées PS3 tronquées.")
            val b = ByteBuffer.wrap(copy).order(ByteOrder.BIG_ENDIAN)
            val id = b.getInt(pos)
            val size = b.getInt(pos + 4)
            if (size < 0 || pos.toLong() + 8L + size > copy.size) throw IOException("Métadonnée PS3 invalide.")
            if (id == 4 && size == 8) {
                val old = b.getLong(pos + 8)
                if (old == h.totalSize) b.putLong(pos + 8, total)
                else if (old == h.dataSize) b.putLong(pos + 8, data)
            }
            pos += 8 + size
        }
        return copy
    }

    private fun debugDigestBlocks(header: ByteArray, meta: ByteArray): Pair<ByteArray, ByteArray> {
        val headerHash = MessageDigest.getInstance("SHA-1").digest(header).copyOfRange(3, 19)
        val metaHash = MessageDigest.getInstance("SHA-1").digest(meta).copyOfRange(3, 19)
        val a = debugKeystream(metaHash, 0L, 0x30)
        val b = debugKeystream(headerHash, 0L, 0x30)
        val headerPad = ByteArray(0x30) { (a[it].toInt() xor b[it].toInt()).toByte() }
        return (headerHash + headerPad) to (metaHash + a)
    }

    private fun streamItem(item: Item, channel: FileChannel, consume: (ByteArray, Int) -> Unit) {
        if (item.added != null) {
            context.contentResolver.openInputStream(item.added)?.use { input ->
                val buffer = ByteArray(512 * 1024)
                var left = item.size
                while (left > 0L) {
                    val count = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                    if (count < 0) throw IOException("Le fichier ajouté a été tronqué.")
                    if (count == 0) continue
                    consume(buffer, count)
                    left -= count
                }
                if (input.read() != -1) throw IOException("Le fichier ajouté a changé de taille.")
            } ?: throw IOException("Fichier ajouté illisible.")
        } else {
            var offset = 0L
            while (offset < item.size) {
                val count = minOf(512L * 1024L, item.size - offset).toInt()
                val plain = decryptRegion(channel, sourceHeader, item.offset + offset, count)
                consume(plain, plain.size)
                offset += plain.size
            }
        }
    }

    private fun decryptRegion(channel: FileChannel, h: Header, position: Long, size: Int): ByteArray {
        if (size == 0) return ByteArray(0)
        val aligned = position and -16L
        val prefix = (position - aligned).toInt()
        val length = ((prefix.toLong() + size + 15L) and -16L).toInt()
        val encrypted = readAt(channel, h.dataOffset + aligned, length)
        return cryptDebug(encrypted, h.qa, aligned).copyOfRange(prefix, prefix + size)
    }

    private fun cryptDebug(input: ByteArray, key: ByteArray, position: Long): ByteArray {
        if (position % 16L != 0L || input.size % 16 != 0) throw IOException("Alignement PS3 invalide.")
        val mask = debugKeystream(key, position / 16L, input.size)
        return ByteArray(input.size) { (input[it].toInt() xor mask[it].toInt()).toByte() }
    }

    private fun debugKeystream(key: ByteArray, firstBlock: Long, size: Int): ByteArray {
        val output = ByteArray(size)
        val sha = MessageDigest.getInstance("SHA-1")
        var block = 0
        while (block * 16 < size) {
            val seed = ByteArray(64)
            System.arraycopy(key, 0, seed, 0, 8)
            System.arraycopy(key, 0, seed, 8, 8)
            System.arraycopy(key, 8, seed, 16, 8)
            System.arraycopy(key, 8, seed, 24, 8)
            ByteBuffer.wrap(seed).order(ByteOrder.BIG_ENDIAN).putLong(56, firstBlock + block)
            val digest = sha.digest(seed)
            System.arraycopy(digest, 0, output, block * 16, minOf(16, size - block * 16))
            block++
        }
        return output
    }

    private fun readAt(channel: FileChannel, offset: Long, size: Int): ByteArray {
        if (offset < 0L || size < 0 || offset > channel.size() || size.toLong() > channel.size() - offset) {
            throw IOException("Lecture PS3 hors limites.")
        }
        val bytes = ByteArray(size)
        val buffer = ByteBuffer.wrap(bytes)
        var at = offset
        while (buffer.hasRemaining()) {
            val count = channel.read(buffer, at)
            if (count <= 0) throw IOException("Lecture PS3 incomplète.")
            at += count
        }
        return bytes
    }

    private fun uriSize(uri: Uri): Long {
        val descriptorSize = context.contentResolver.openFileDescriptor(uri, "r")?.use {
            it.statSize.coerceAtLeast(0L)
        } ?: 0L
        val documentSize = DocumentFile.fromSingleUri(context, uri)?.length()?.coerceAtLeast(0L) ?: 0L
        val columnSize = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0).coerceAtLeast(0L) else 0L
        } ?: 0L
        val reported = listOf(descriptorSize, documentSize, columnSize).filter { it > 0L }.distinct()
        if (reported.size > 1) throw IOException("Les fournisseurs SAF indiquent des tailles différentes pour le fichier ajouté.")
        val size = reported.firstOrNull() ?: 0L
        if (size == 0L) {
            val probe = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Fichier ajouté illisible.")
            probe.use {
                if (it.read() != -1) throw IOException("Le fournisseur SAF ne rapporte pas la taille du fichier ajouté.")
            }
        }
        return size
    }

    private fun validatePath(path: String) {
        if (path.isBlank() || path.length > 4096 || path.startsWith("/") ||
            path.split('/').any { it.isBlank() || it == "." || it == ".." || it.contains('\u0000') }) {
            throw IOException("Chemin PS3 invalide : $path")
        }
    }

    private fun align16(value: Long): Long = Math.addExact(value, 15L) / 16L * 16L
    private fun putInt(bytes: ByteArray, offset: Int, value: Int) {
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).putInt(offset, value)
    }
    private fun putLong(bytes: ByteArray, offset: Int, value: Long) {
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).putLong(offset, value)
    }
}
