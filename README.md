# 🎮 PS5 PKG Merger & Splitter

A modern, cross-platform GUI tool built with **Kotlin** and **Jetpack Compose** to easily manage large PlayStation package files (**PS3, PS4, PS5**):
* **Merger:** Join split PKG parts (`_0.pkg`, `_1.pkg`, etc.) into a single complete file with **SHA-256** integrity verification.
* **Splitter:** Split oversized PKG files into smaller chunks to fit them onto FAT32 storage devices.

---

## ✨ Features

* **Cross-Platform Support:** Available for both **Android** and **Windows Desktop**.
* **Dual Mode:** Seamlessly switch between merging and splitting files.
* **SHA-256 Verification:** Automatic integrity checks to ensure files are never corrupted.
* **Clean Material UI:** Intuitive and lightweight graphical interface.

---

## 📥 Installation

1. Go to the [**Releases**](https://github.com/Ridagames/PS-PKG-MERGER/releases) section.
2. Download the latest version for your platform (**Android APK** or **Windows Desktop package**).

---

## 💻 Tech Stack

* **Language:** Kotlin and Rust
* **Build System:** Gradle (Kotlin DSL), Cargo & GitHub Actions CI/CD

---

## Third-party engine attribution

The Android converter includes **PS5 Dump Forge** from [quer3q/ps5-dump-forge](https://github.com/quer3q/ps5-dump-forge), licensed under **GNU GPL v3 or later (GPL-3.0-or-later)**. The Android integration uses upstream revision `5fd2ce865fcf6d51f1f29f46b57d57fd22a94c70` (engine version 0.7.0). The JNI bridge is in `native/ps5-engine/` and is distributed under the same license. The upstream source and license are available at the linked project and exact revision.
