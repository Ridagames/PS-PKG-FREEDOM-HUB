package com.venice.pkgmerger

/**
 * Pont JNI vers le moteur Rust Dump Forge compilé pour Android ARM64.
 */
internal object NativeEngine {
    init {
        System.loadLibrary("ps5engine")
    }

    external fun convert(
        sourcePath: String,
        outputPath: String,
        targetFormat: String,
        innerFormat: String,
        patchBasePath: String
    ): String
}
