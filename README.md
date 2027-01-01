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

* **Language:** 100% Kotlin
* **UI Framework:** Jetpack Compose / Compose Multiplatform
* **Build System:** Gradle (Kotlin DSL) & GitHub Actions CI/CD
## License

PS PKG Freedom Hub is distributed under the **GNU General Public License v3.0 or later (GPL-3.0-or-later)**. See the [LICENSE](LICENSE) file for the complete license text.

This project integrates **PS5 Dump Forge** by [quer3q](https://github.com/quer3q/ps5-dump-forge), pinned to a specific upstream revision. Dump Forge is also distributed under GPL-3.0-or-later. Its original copyright and license notices must be preserved. Other third-party components may remain subject to their own license terms.
