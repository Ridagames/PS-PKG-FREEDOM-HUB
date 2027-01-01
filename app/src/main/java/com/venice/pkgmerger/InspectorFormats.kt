package com.venice.pkgmerger

import java.util.Locale

/** Extensions accepted by the Inspector's read-only package reader. */
internal object InspectorFormats {
    val readableExtensions: Set<String> = setOf(
        "pkg", "fpkg", "exfat", "ffpkg", "ffpfs", "ffpfsc"
    )

    fun normalize(extension: String): String {
        val normalized = extension.lowercase(Locale.ROOT).removePrefix(".")
        return if (normalized == "fpkg") "pkg" else normalized
    }
}
