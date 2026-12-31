package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import java.io.IOException
import java.util.Locale

/**
 * Lit les métadonnées PKG dans l'en-tête, sans charger plusieurs Mo en mémoire.
 * La taille provient d'abord du descripteur réellement ouvert, puis des métadonnées SAF.
 */
internal object PkgInspector {
    internal data class Info(
        val valid: Boolean,
        val platform: String,
        val contentId: String,
        val region: String,
        val size: Long
    )

    // Le Content ID complet peut contenir le préfixe éditeur/région et le suffixe _00-...
    // On garde séparément l'identifiant produit pour détecter la console.
    private val idPattern = Regex(
        """(?:([A-Z]{2}\d{4})-)?((?:CUSA|CUSX|PPSA|PPSH|PPSM|PPSL|LAPY|BLES|BLUS|BLJM|BLAS|BCES|BCUS|BCJS|BLKS|NPEA|NPEB|NPEJ|NPJA|NPUB|NPUA)\d{5})(?:_([A-Z0-9-]{1,32}))?""",
        RegexOption.IGNORE_CASE
    )

    fun size(context: Context, uri: Uri): Long {
        val resolver = context.contentResolver
        val descriptorSize = try {
            resolver.openFileDescriptor(uri, "r")?.use { pfd ->
                val statSize = Os.fstat(pfd.fileDescriptor).st_size.coerceAtLeast(0L)
                statSize
            } ?: 0L
        } catch (_: Exception) { 0L }
        if (descriptorSize > 0L) return descriptorSize

        return try {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst() && column >= 0 && !cursor.isNull(column))
                    cursor.getLong(column).coerceAtLeast(0L)
                else 0L
            } ?: 0L
        } catch (_: Exception) { 0L }
    }

    fun inspect(context: Context, uri: Uri): Info {
        val resolver = context.contentResolver
        return try {
            resolver.openFileDescriptor(uri, "r")?.use { pfd ->
                val fd = pfd.fileDescriptor
                val stat = Os.fstat(fd)
                // Ne jamais faire SEEK_END sur un descripteur SAF : certains fournisseurs
                // matérialisent ou parcourent le fichier entier (plusieurs dizaines de Go).
                // fstat + métadonnées SAF suffisent ; une taille inconnue reste à 0.
                val totalSize = stat.st_size.coerceAtLeast(0L).takeIf { it > 0L } ?: size(context, uri)
                if (totalSize in 1L..127L) return@use Info(false, "Inconnu", "", "Inconnue", totalSize)

                val header = ByteArray(0x1000)
                var read = 0
                var zeroReads = 0
                while (read < header.size) {
                    val count = Os.pread(fd, header, read, header.size - read, read.toLong())
                    if (count < 0) break
                    if (count == 0) {
                        zeroReads++
                        if (zeroReads >= 8) break
                        try { Thread.sleep(10L) } catch (interrupted: InterruptedException) {
                            Thread.currentThread().interrupt()
                            throw IOException("Lecture du header PKG interrompue", interrupted)
                        }
                        continue
                    }
                    zeroReads = 0
                    read += count
                }
                if (read < 128) return@use Info(false, "Inconnu", "", "Inconnue", totalSize)

                val magic = header[0] == 0x7F.toByte() && (
                    header[1] == 'P'.code.toByte() && header[2] == 'K'.code.toByte() && header[3] == 'G'.code.toByte() ||
                    header[1] == 'C'.code.toByte() && header[2] == 'N'.code.toByte() && header[3] == 'T'.code.toByte() ||
                    header[1] == 'F'.code.toByte() && header[2] == 'I'.code.toByte() && header[3] == 'H'.code.toByte()
                )
                if (!magic) return@use Info(false, "Invalide", "", "Inconnue", totalSize)

                // Cherche dans tout l'en-tête (4 Ko maximum) : l'offset du Content ID
                // varie selon les familles de PKG. Le champ fixe n'est qu'un secours.
                val text = String(header, 0, read, Charsets.ISO_8859_1)
                val fixedId = if (read > 0x30) {
                    String(header, 0x30, minOf(0x80, read - 0x30), Charsets.ISO_8859_1)
                } else ""
                val match = idPattern.find(text) ?: idPattern.find(fixedId)
                val productId = match?.groupValues?.getOrNull(2)?.uppercase(Locale.ROOT).orEmpty()
                // Ne pas tronquer le Content ID : conserver aussi le préfixe éditeur
                // et le suffixe de licence lorsqu'ils sont présents.
                val contentId = match?.value?.uppercase(Locale.ROOT).orEmpty()
                // Le préfixe est par exemple UP0001 ou EP0001 : la région est ses 2 premières lettres.
                val regionPrefix = match?.groupValues?.getOrNull(1)?.take(2)?.uppercase(Locale.ROOT).orEmpty()

                val platform = when {
                    productId.startsWith("PPSA") || productId.startsWith("PPSH") ||
                        productId.startsWith("PPSM") || productId.startsWith("PPSL") -> "PS5"
                    productId.startsWith("CUSA") || productId.startsWith("CUSX") ||
                        productId.startsWith("LAPY") -> "PS4"
                    productId.startsWith("BLES") || productId.startsWith("BLUS") ||
                        productId.startsWith("BLJM") || productId.startsWith("BLAS") ||
                        productId.startsWith("BCES") || productId.startsWith("BCUS") ||
                        productId.startsWith("BCJS") || productId.startsWith("BLKS") ||
                        productId.startsWith("NPEA") || productId.startsWith("NPEB") ||
                        productId.startsWith("NPEJ") || productId.startsWith("NPJA") ||
                        productId.startsWith("NPUB") || productId.startsWith("NPUA") -> "PS3"
                    else -> "Inconnue"
                }

                val region = when {
                    productId.startsWith("BLES") || productId.startsWith("BCES") ||
                        productId.startsWith("NPEA") || productId.startsWith("NPEB") -> "Europe"
                    productId.startsWith("BLUS") || productId.startsWith("BCUS") ||
                        productId.startsWith("NPUB") -> "États-Unis"
                    productId.startsWith("BLJM") || productId.startsWith("BCJS") ||
                        productId.startsWith("NPJA") || productId.startsWith("NPEJ") -> "Japon"
                    productId.startsWith("BLAS") || productId.startsWith("BLKS") ||
                        productId.startsWith("NPUA") -> "Asie"
                    regionPrefix in setOf("EP", "BP", "EU") -> "Europe"
                    regionPrefix in setOf("UP", "US") -> "États-Unis"
                    regionPrefix == "HP" -> "Asie"
                    regionPrefix == "JP" -> "Japon"
                    regionPrefix in setOf("AP", "AS", "HK", "TW") -> "Asie"
                    regionPrefix in setOf("KP", "KO") -> "Corée"
                    else -> "Inconnue"
                }
                Info(true, platform, contentId, region, totalSize)
            } ?: Info(false, "Invalide", "", "Inconnue", 0L)
        } catch (_: Exception) {
            Info(false, "Invalide", "", "Inconnue", size(context, uri))
        }
    }
}
