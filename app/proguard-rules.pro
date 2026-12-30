# Rust JNI resolves these methods by their exact JVM names.
-keep class com.venice.pkgmerger.NativeEngine { *; }
-keep interface com.venice.pkgmerger.NativeProgressCallback { *; }

# SAF adapters are passed to native code and inspected through JNI.
-keep class com.venice.pkgmerger.SafSourceAdapter { *; }
-keep class com.venice.pkgmerger.SafWritableSourceAdapter { *; }
-keep class com.venice.pkgmerger.SafOutputAdapter { *; }
-keep class com.venice.pkgmerger.SourceRangePatch { *; }

-keepclasseswithmembers class * {
    native <methods>;
}

# Folder inspection passes this adapter to Dump Forge, which resolves its methods through JNI.
-keep class com.venice.pkgmerger.SafTreeSourceAdapter { *; }

# Native progress callbacks are invoked from Rust; keep every concrete implementation.
-keep class * implements com.venice.pkgmerger.NativeProgressCallback { *; }
