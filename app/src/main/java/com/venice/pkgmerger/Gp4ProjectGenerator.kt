package com.venice.pkgmerger

import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TreeSet

/** Génération d'un projet GP4 PS4 à partir d'un dump PS4 inspecté. */
internal object Gp4ProjectGenerator {
    private val generatedByPackageTools = setOf(
        "sce_sys/param.json",
        "sce_sys/keystone",
        "sce_sys/license.dat",
        "sce_sys/license.info",
        "sce_sys/psreserved.dat",
        "sce_sys/playgo-chunk.dat",
        "sce_sys/playgo-chunk.sha",
        "sce_sys/playgo-manifest.xml",
        "sce_sys/app/playgo-manifest.xml",
        "sce_sys/app/playgo-chunk.dat",
        "sce_sys/app/playgo-chunk.sha",
        "sce_sys/pubtoolinfo.dat"
    )

    fun build(info: DumpForgeInfo, playgoManifestXml: String? = null): String {
        require(info.platform == "PS4") { "La génération GP4 est réservée aux dumps PS4." }
        val contentId = info.contentId.trim()
        require(contentId.length == 36 && contentId.all { it.code in 0x20..0x7E }) {
            "Content ID PS4 absent ou invalide : 36 caractères sont requis."
        }
        val normalizedFiles = info.files.mapNotNull { item ->
            val path = normalize(item.path) ?: return@mapNotNull null
            if (!item.readable || path.lowercase(Locale.ROOT) in generatedByPackageTools) null else path
        }.distinct().sorted()
        require(normalizedFiles.any { it.equals("sce_sys/param.sfo", true) }) {
            "Le dump ne contient pas sce_sys/param.sfo."
        }

        val directories = TreeSet<String>()
        fun addDirectoryAndParents(raw: String) {
            var path = normalize(raw) ?: return
            while (path.isNotEmpty()) {
                directories.add(path)
                path = path.substringBeforeLast('/', "")
            }
        }
        normalizedFiles.forEach { path ->
            val parent = path.substringBeforeLast('/', "")
            if (parent.isNotEmpty()) addDirectoryAndParents(parent)
        }
        info.emptyDirs.forEach(::addDirectoryAndParents)

        val passcodeBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val passcode = passcodeBytes.joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 255) }
        val volumeType = if (info.totalBytes > 25L * 1024L * 1024L * 1024L) "digital50" else "digital25"
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val xml = StringBuilder(64 * 1024)
        xml.append("<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\"?>\n")
        xml.append("<psproject fmt=\"gp4\" version=\"1000\">\n")
        xml.append("  <volume>\n")
        xml.append("    <volume_type>").append(volumeType).append("</volume_type>\n")
        xml.append("    <volume_id>PS4VOLUME</volume_id>\n")
        xml.append("    <volume_ts>").append(timestamp).append("</volume_ts>\n")
        xml.append("    <package content_id=\"").append(xmlEscape(contentId))
            .append("\" passcode=\"").append(passcode).append("\"/>\n")
        val chunkInfoXml=if(playgoManifestXml.isNullOrBlank()) {
            """<chunk_info chunk_count="1" scenario_count="1">
      <chunks><chunk id="0" layer_no="0" label="Chunk #0"/></chunks>
      <scenarios default_id="0"><scenario id="0" type="sp" initial_chunk_count="1" label="Scenario #0">0</scenario></scenarios>
    </chunk_info>"""
        } else {
            Regex("""(?is)<chunk_info\b.*?</chunk_info>""").find(playgoManifestXml)?.value
                ?: throw IllegalArgumentException("Le manifeste PlayGo du dump ne contient pas de bloc chunk_info valide.")
        }
        xml.append("    ").append(chunkInfoXml.trim()).append('\n')
        xml.append("  </volume>\n")
        xml.append("  <files img_no=\"0\">\n")
        normalizedFiles.forEach { path ->
            val target = xmlEscape(path)
            val original = xmlEscape(".\\" + path.replace('/', '\\'))
            xml.append("    <file targ_path=\"").append(target)
                .append("\" orig_path=\"").append(original).append("\"/>\n")
        }
        xml.append("  </files>\n")
        xml.append("  <rootdir>\n")
        fun renderDirectories(parent: String, depth: Int) {
            val children = directories.filter { it.substringBeforeLast('/', "") == parent }
            children.forEach { child ->
                val name = child.substringAfterLast('/')
                val hasChildren = directories.any { it.startsWith("$child/") && it.substringBeforeLast('/', "") == child }
                val indent = "    ".repeat(depth)
                if (hasChildren) {
                    xml.append(indent).append("<dir targ_name=\"").append(xmlEscape(name)).append("\">\n")
                    renderDirectories(child, depth + 1)
                    xml.append(indent).append("</dir>\n")
                } else {
                    xml.append(indent).append("<dir targ_name=\"").append(xmlEscape(name)).append("\"/>\n")
                }
            }
        }
        renderDirectories("", 2)
        xml.append("  </rootdir>\n")
        xml.append("</psproject>\n")
        return xml.toString()
    }

    private fun normalize(raw: String): String? {
        val path = raw.replace('\\', '/').trim('/').replace(Regex("/+"), "/")
        if (path.isBlank()) return null
        if (path.split('/').any { it.isBlank() || it == "." || it == ".." || it.indexOf('\u0000') >= 0 }) return null
        return path
    }

    private fun xmlEscape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
