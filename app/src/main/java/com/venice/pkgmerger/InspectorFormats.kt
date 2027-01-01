package com.venice.pkgmerger

/** Extensions accepted by the Inspector's read-only package reader. */
internal object InspectorFormats {
    val readableExtensions: Set<String> = setOf(
        "pkg", "fpkg", "exfat", "ffpkg", "ffpfs", "ffpfsc"
    )

    fun normalize(extension: String): String {
        val normalized = extension.lowercase().removePrefix(".")
        return if (normalized == "fpkg") "pkg" else normalized
    }
}
