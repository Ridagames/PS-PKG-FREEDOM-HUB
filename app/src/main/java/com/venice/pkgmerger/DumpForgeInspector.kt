package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/** Métadonnées natives Dump Forge, partagées entre le convertisseur et Fusion/Splitter. */
internal data class DumpForgeFile(val path: String, val size: Long, val offset: Long = 0L, val readable: Boolean = true, val sourcePath: String? = null)

internal fun safeDumpInternalPath(raw: String): String? {
    if (raw.contains('\\')) return null
    if (raw.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(raw)) return null
    if (raw.endsWith("/") || raw.contains("//")) return null
    val normalized = raw
    if (normalized.isEmpty()) return null
    val parts = normalized.split('/')
    if (parts.any { it.isEmpty() || it == "." || it == ".." || it.indexOf('\u0000') >= 0 }) return null
    return normalized
}

internal data class DumpForgeInfo(
    val kind: String,
    val title: String,
    val titleId: String,
    val contentId: String,
    val version: String,
    val firmware: String,
    val sdk: String,
    val totalBytes: Long,
    val sourceBytes: Long,
    val ps4Kind: String,
    val entitlementKey: String,
    val coverDataUrl: String,
    val details: List<String>,
    val findings: List<String>,
    val files: List<DumpForgeFile>,
    val emptyDirs: List<String>,
    val applicationCategoryType: String = "",
    val masterVersion: String = "",
    val conceptId: String = "",
    val applicationDrmType: String = ""
) {
    val platform: String
        get() {
            val id = (titleId.ifBlank { contentId }).uppercase(Locale.ROOT)
            return when {
                id.startsWith("PPSA") || id.startsWith("PPSH") || id.startsWith("PPSM") || id.startsWith("PPSL") -> "PS5"
                id.startsWith("CUSA") || id.startsWith("CUSX") || id.startsWith("LAPY") -> "PS4"
                listOf("BLES", "BLUS", "BLJM", "BLAS", "BCES", "BCUS", "BCJS", "BLKS", "NPEA", "NPEB", "NPEJ", "NPJA", "NPUB", "NPUA").any(id::startsWith) -> "PS3"
                else -> "Inconnue"
            }
        }

    val region: String
        get() {
            val id = contentId.uppercase(Locale.ROOT)
            val prefix = Regex("""^([A-Z]{2})\d{4}-""").find(id)?.groupValues?.getOrNull(1).orEmpty()
            return when {
                listOf("BLES", "BCES", "NPEA", "NPEB").any(id::startsWith) -> "Europe"
                listOf("BLUS", "BCUS", "NPUB").any(id::startsWith) -> "États-Unis"
                listOf("BLJM", "BCJS", "NPJA", "NPEJ").any(id::startsWith) -> "Japon"
                listOf("BLAS", "BLKS", "NPUA").any(id::startsWith) -> "Asie"
                prefix in setOf("EP", "BP", "EU") -> "Europe"
                prefix in setOf("UP", "US") -> "États-Unis"
                prefix == "HP" -> "Asie"
                prefix == "JP" -> "Japon"
                prefix in setOf("AP", "AS", "HK", "TW") -> "Asie"
                prefix in setOf("KP", "KO") -> "Corée"
                else -> "Inconnue"
            }
        }

    fun display(): String = buildString {
        append("► ").append(kind.uppercase(Locale.ROOT)).append(" • ").append(platform)
        if (title.isNotBlank()) append("\n• JEU: ").append(title)
        if (titleId.isNotBlank()) append("\n• TITLE ID: ").append(titleId)
        if (contentId.isNotBlank()) append("\n• CONTENT ID: ").append(contentId)
        append("\n• REGION: ").append(region)
        if (version.isNotBlank()) append("\n• VERSION: ").append(version)
        if (firmware.isNotBlank()) append("\n• FIRMWARE: ").append(firmware)
        if (sdk.isNotBlank()) append("\n• SDK: ").append(sdk)
        if (totalBytes > 0L) append("\n• DATA: ").append(totalBytes)
        details.take(5).forEach { append("\n• ").append(it) }
        findings.take(3).forEach { append("\n⚠ ").append(it) }
    }
}

internal object DumpForgeInspector {
    private const val SAF_KEY = "8f31a9d2c4e647b0a15d9c3e7f2a6b40"

    fun inspectFile(context: Context, uri: Uri, extension: String): DumpForgeInfo? {
        // ".fpkg" is a user-facing alias for the PS4/PS5 PKG container.
        // Dump Forge identifies the actual package from its header, so always expose it as ".pkg".
        val requestedExtension = extension.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }.ifBlank { "bin" }
        val safeExtension = if (requestedExtension == "fpkg") "pkg" else requestedExtension
        val relative = "__source__/source.$safeExtension"
        val remotePath = "flink://$SAF_KEY/$relative"
        val adapter = SafSourceAdapter(context, uri, relative)
        return try {
            val header = adapter.readAt(relative, 0L, 8)
            val isPs3Npdrm = header.size >= 8 &&
                header[0] == 0x7F.toByte() && header[1] == 'P'.code.toByte() &&
                header[2] == 'K'.code.toByte() && header[3] == 'G'.code.toByte() &&
                (((header[6].toInt() and 255) shl 8) or (header[7].toInt() and 255)) == 1
            if (isPs3Npdrm) {
                val raw = NativeEngine.inspectPs3Remote(remotePath, adapter)
                parsePs3(raw) ?: throw IOException("Analyse PKG PS3 impossible : " + raw.removePrefix("ERROR: "))
            } else {
                val raw = try { NativeEngine.inspectRemote(remotePath, adapter) }
                    catch (error: Throwable) { "ERROR: " + (error.message ?: error.javaClass.simpleName) }
                val standardAttempt = runCatching { parse(raw) }
                val standard = standardAttempt.getOrNull()
                if (standard != null) standard
                else if (safeExtension == "pkg") {
                    val ps3Raw = try { NativeEngine.inspectPs3Remote(remotePath, adapter) }
                        catch (error: Throwable) { "ERROR: " + (error.message ?: error.javaClass.simpleName) }
                    val ps3Attempt = runCatching { parsePs3(ps3Raw) }
                    ps3Attempt.getOrNull() ?: throw IOException(
                        "Dump Forge : " + (standardAttempt.exceptionOrNull()?.message ?: raw.removePrefix("ERROR: ")) +
                            "\nAnalyse PS3 : " + (ps3Attempt.exceptionOrNull()?.message ?: ps3Raw.removePrefix("ERROR: "))
                    )
                } else {
                    throw IOException(
                        standardAttempt.exceptionOrNull()?.message
                            ?: raw.removePrefix("ERROR: ").ifBlank { "Format non reconnu par Dump Forge." }
                    )
                }
            }
        } finally { adapter.close() }
    }

    fun readPs3Item(context: Context, uri: Uri, extension: String, internalPath: String): ByteArray? {
        val safeExtension = extension.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }.ifBlank { "pkg" }
        val relative = "__source__/source.$safeExtension"
        val remotePath = "flink://$SAF_KEY/$relative"
        val adapter = try { SafSourceAdapter(context, uri, relative) } catch (_: Exception) { return null }
        return try { NativeEngine.readPs3ItemRemote(remotePath, adapter, internalPath) } catch (_: Throwable) { null } finally { adapter.close() }
    }

    fun readPs3ItemRange(context: Context, uri: Uri, extension: String, absoluteFileOffset: Long, fileSize: Long, offset: Long, length: Int): ByteArray? {
        if(absoluteFileOffset<0L || fileSize<0L || offset<0L || length<=0 || length>4*1024*1024 ||
            offset>fileSize || length.toLong()>fileSize-offset) return null
        val safeExtension = extension.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }.ifBlank { "pkg" }
        val relative = "__source__/source.$safeExtension"
        val remotePath = "flink://$SAF_KEY/$relative"
        val adapter = try { SafSourceAdapter(context, uri, relative) } catch (_: Exception) { return null }
        return try { NativeEngine.readPs3ItemRangeRemote(remotePath, adapter, absoluteFileOffset, offset, fileSize, length) } catch (_: Throwable) { null } finally { adapter.close() }
    }

    fun readSourceRange(context: Context, uri: Uri, extension: String, offset: Long, length: Int): ByteArray? {
        if (offset < 0L || length < 0 || length > 4 * 1024 * 1024) return null
        val safeExtension = extension.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }.ifBlank { "pkg" }
        val relative = "__source__/source.$safeExtension"
        val adapter = try { SafSourceAdapter(context, uri, relative) } catch (_: Exception) { return null }
        return try { adapter.readAt(relative, offset, length) } catch (_: Throwable) { null } finally { adapter.close() }
    }

    fun readRange(context: Context, uri: Uri, extension: String, internalPath: String, offset: Long, length: Int): ByteArray? {
        // Toutes les lectures de contenu passent par un chemin interne relatif et une plage bornée.
        if (offset < 0L || length < 0 || length > 4 * 1024 * 1024 || offset > Long.MAX_VALUE - length.toLong()) return null
        val safePath = safeDumpInternalPath(internalPath) ?: return null
        if (safePath != internalPath.replace('\\', '/').trim('/').replace(Regex("/+"), "/")) return null
        val safeExtension = extension.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }.ifBlank { "pkg" }
        val relative = "__source__/source.$safeExtension"
        val remotePath = "flink://$SAF_KEY/$relative"
        val adapter = try { SafSourceAdapter(context, uri, relative) } catch (_: Exception) { return null }
        return try { NativeEngine.readFileRange(remotePath, adapter, safePath, offset, length) } catch (_: Throwable) { null } finally { adapter.close() }
    }
    fun inspectFolder(context: Context, treeUri: Uri, subfolderPath: String? = null): DumpForgeInfo {
        val relative = "__source__"
        val remotePath = "flink://$SAF_KEY/$relative"
        val adapter = SafTreeSourceAdapter(context, treeUri, relative, subfolderPath)
        return try {
            val raw=NativeEngine.inspectRemote(remotePath, adapter)
            parse(raw) ?: throw IOException(raw.removePrefix("ERROR: ").ifBlank { "Dump Forge n'a pas pu indexer le dossier sélectionné." })
        } finally { adapter.close() }
    }

    fun readFolderRange(
        context: Context,
        treeUri: Uri,
        internalPath: String,
        offset: Long,
        length: Int,
        subfolderPath: String? = null
    ): ByteArray? {
        if (offset < 0L || length < 0 || length > 4 * 1024 * 1024) return null
        val relative = "__source__"
        val remotePath = "flink://$SAF_KEY/$relative"
        val adapter = try { SafTreeSourceAdapter(context, treeUri, relative, subfolderPath) } catch (_: Exception) { return null }
        return try { adapter.readAt("$relative/${internalPath.trimStart('/')}", offset, length) }
        catch (_: Throwable) { null }
        finally { adapter.close() }
    }

    private fun parsePs3(result: String): DumpForgeInfo? {
        if (!result.startsWith("OK:")) return null
        return try {
            val json = JSONObject(result.removePrefix("OK:"))
            // An inspection response without an explicit file index is not a valid tree.
            // Keep a genuinely empty tree valid, but never turn a missing index into success.
            val fileIndex = json.optJSONArray("files")
                ?: throw IOException("Index PS3 absent : le lecteur n'a fourni aucune liste de fichiers.")
            fun str(key: String) = json.optString(key).takeUnless { it == "null" }.orEmpty()
            val details = json.optJSONArray("details")?.let { a ->
                (0 until a.length()).mapNotNull { i -> a.optString(i).takeIf { it.isNotBlank() } }
            }.orEmpty()
            val findings = json.optJSONArray("findings")?.let { a ->
                (0 until a.length()).mapNotNull { i -> a.optString(i).takeIf { it.isNotBlank() } }
            }.orEmpty()
            val files = fileIndex.let { array ->
                (0 until array.length()).map { i ->
                    val item=array.optJSONObject(i)
                        ?: throw IOException("Entrée PS3 #${i+1} invalide : objet de fichier absent.")
                    val path=safeDumpInternalPath(item.optString("path"))
                        ?: throw IOException("Entrée PS3 #${i+1} sans chemin interne sûr.")
                    val size=item.optLong("size",-1L)
                    val offset=item.optLong("offset",-1L)
                    if(size < -1L) throw IOException("Taille PS3 invalide pour $path.")
                    val declaredReadable=item.optBoolean("readable",true)
                    if(declaredReadable && (size<0L || offset<0L || offset>Long.MAX_VALUE-size)) {
                        throw IOException("Plage PS3 invalide pour $path.")
                    }
                    DumpForgeFile(path,size,offset.takeIf { it>=0L } ?: 0L,declaredReadable)
                }
            }.orEmpty()
            val emptyDirs=json.optJSONArray("empty_dirs")?.let { array ->
                (0 until array.length()).map { i ->
                    safeDumpInternalPath(array.optString(i))
                        ?: throw IOException("Dossier PS3 #${i+1} sans chemin interne sûr.")
                }
            }.orEmpty()
            DumpForgeInfo(
                kind = str("kind"),
                title = str("title"),
                titleId = str("title_id"),
                contentId = str("content_id"),
                version = str("version"),
                firmware = "",
                sdk = "",
                totalBytes = json.optLong("total_bytes", 0L).coerceAtLeast(0L),
                sourceBytes = json.optLong("file_bytes", 0L).coerceAtLeast(0L),
                ps4Kind = "",
                entitlementKey = "",
                coverDataUrl = "",
                details = details,
                findings = findings,
                files = files,
                emptyDirs = emptyDirs
            )
        } catch (error: Exception) {
            throw IOException("Index PS3 invalide : ${error.message ?: "erreur inconnue"}", error)
        }
    }

    private fun parse(result: String): DumpForgeInfo? {
        if (!result.startsWith("OK:")) return null
        return try {
            val json = JSONObject(result.removePrefix("OK:"))
            // A missing file index is an inspection failure, not an empty package.
            val fileIndex = json.optJSONArray("files")
                ?: throw IOException("Index du package absent : le lecteur n'a fourni aucune liste de fichiers.")
            fun str(key: String) = json.optString(key).takeUnless { it == "null" }.orEmpty()
            fun strings(key: String): List<String> {
                val array = json.optJSONArray(key) ?: return emptyList()
                return (0 until array.length()).mapNotNull { i -> array.optString(i).takeIf { it.isNotBlank() } }
            }
            val param = json.optJSONObject("param_json")
            val title = str("title_name").ifBlank { param?.optString("localizedParameters").orEmpty() }
            val files = fileIndex.let { array ->
                (0 until array.length()).map { i ->
                    val item=array.optJSONObject(i)
                        ?: throw IOException("Entrée #${i+1} invalide : objet de fichier absent.")
                    val path=safeDumpInternalPath(item.optString("path"))
                        ?: throw IOException("Entrée #${i+1} sans chemin interne sûr.")
                    val size=item.optLong("size",-1L)
                    if(size<0L) throw IOException("Taille invalide pour $path.")
                    DumpForgeFile(path,size,0L,true)
                }
            }.orEmpty()
            val emptyDirs = json.optJSONArray("empty_dirs")?.let { array ->
                (0 until array.length()).map { i ->
                    safeDumpInternalPath(array.optString(i))
                        ?: throw IOException("Dossier #${i+1} sans chemin interne sûr.")
                }
            }.orEmpty()
            DumpForgeInfo(
                kind = str("kind"),
                title = title,
                titleId = str("title_id"),
                contentId = str("content_id"),
                version = str("version"),
                firmware = str("firmware"),
                sdk = str("sdk"),
                totalBytes = json.optLong("total_bytes", 0L).coerceAtLeast(0L),
                sourceBytes = json.optLong("file_bytes", 0L).coerceAtLeast(0L),
                ps4Kind = str("ps4_kind"),
                entitlementKey = str("entitlement_key"),
                coverDataUrl = str("cover"),
                details = strings("details"),
                findings = strings("findings"),
                files = files,
                emptyDirs = emptyDirs,
                applicationCategoryType = param?.opt("applicationCategoryType")?.toString().orEmpty(),
                masterVersion = param?.optString("masterVersion").orEmpty(),
                conceptId = param?.optString("conceptId").orEmpty(),
                applicationDrmType = param?.optString("applicationDrmType").orEmpty()
            )
        } catch (error: Exception) {
            throw IOException("Index de package invalide : ${error.message ?: "erreur inconnue"}", error)
        }
    }
}
