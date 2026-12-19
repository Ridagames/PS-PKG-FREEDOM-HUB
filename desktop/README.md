# PS PKG Freedom Hub — Desktop

Native JVM desktop port for Windows, Linux and macOS. This project is intentionally isolated from the Android Gradle project.

## Build
Run from this directory with JDK 21 and Gradle 8.7+:

- `gradle run` — launch the desktop application
- `gradle jpackage` — create a native installer for the current operating system
- `gradle jlinkZip` — create a portable runtime image archive

The application window is locked to a phone-like portrait size. The Android app in the repository root remains unchanged.
