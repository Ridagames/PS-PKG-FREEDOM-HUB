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
