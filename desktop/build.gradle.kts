plugins {
    kotlin("jvm") version "1.9.24"
    id("org.openjfx.javafxplugin") version "0.1.0"
    id("org.beryx.jlink") version "3.0.1"
    application
}

group = "com.ridagames"
version = "2.1.0"

repositories { mavenCentral() }

dependencies {
    implementation(kotlin("stdlib"))
}

java {
    toolchain { languageVersion.set(JavaLanguageVersion.of(21)) }
}

javafx {
    version = "21.0.2"
    modules = listOf("javafx.controls", "javafx.media", "javafx.graphics")
}

application {
    mainClass.set("com.ridagames.pkgfreedom.DesktopAppKt")
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    kotlinOptions.jvmTarget = "21"
}

jlink {
    options.set(listOf("--strip-debug", "--compress", "2", "--no-header-files", "--no-man-pages"))
    launcher {
        name = "PS PKG Freedom Hub"
        jvmArgs = listOf("-Dapp.version=$version")
    }
    jpackage {
        val iconExtension = when {
            System.getProperty("os.name").lowercase().contains("win") -> "ico"
            System.getProperty("os.name").lowercase().contains("mac") -> "icns"
            else -> "png"
        }
        imageOptions = listOf("--icon", file("$buildDir/generated/app-icon.$iconExtension").absolutePath)
        imageName = "PS PKG Freedom Hub"
        installerName = "PS-PKG-Freedom-Hub"
        imageOutputDir = file("$buildDir/jpackage")
        installerOutputDir = file("$buildDir/jpackage")
        installerType = when {
            System.getProperty("os.name").lowercase().contains("win") -> null
            System.getProperty("os.name").lowercase().contains("mac") -> "dmg"
            else -> "deb"
        }
        skipInstaller = System.getProperty("os.name").lowercase().contains("win")
        installerOptions = when {
            System.getProperty("os.name").lowercase().contains("mac") -> listOf("--mac-package-name", "PS PKG Freedom Hub")
            System.getProperty("os.name").lowercase().contains("linux") -> listOf("--linux-shortcut")
            else -> emptyList()
        }
    }
}
