package com.venice.pkgmerger

internal interface NativeProgressCallback {
    fun onProgress(stage: String, done: Long, total: Long)
}

internal object NativeEngine {
    init {
        System.loadLibrary("ps5engine")
    }

    external fun inspect(sourcePath: String): String

    external fun inspectRemote(sourcePath: String, adapter: Any): String

    external fun extractCover(sourcePath: String, adapter: SafSourceAdapter): String

    external fun readFileRange(sourcePath: String, adapter: SafSourceAdapter, internalPath: String, offset: Long, length: Int): ByteArray

    external fun cancel()

    external fun convert(
        sourcePath: String,
        outputPath: String,
        targetFormat: String,
        innerFormat: String,
        patchBasePath: String,
        callback: NativeProgressCallback,
        adapter: SafOutputAdapter
    ): String
}
