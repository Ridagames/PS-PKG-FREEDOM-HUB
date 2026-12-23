import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.venice.pkgmerger"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.venice.pkgmerger"
        minSdk = 26
        targetSdk = 34
        versionCode = 220
        versionName = "2.2.0"
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }

    flavorDimensions.add("version")

    productFlavors {
        create("lite") {
            dimension = "version"
            applicationIdSuffix = ".lite"
        }
        create("full") {
            dimension = "version"
        }
    }

    signingConfigs {
        create("release") {
            storeFile = file("release.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
            keyAlias = System.getenv("ALIAS") ?: ""
            keyPassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    testImplementation("junit:junit:4.13.2")
}

// Nettoyage défensif des noms de ressources avant compilation.
tasks.register("sanitizeResourceNames") {
    doLast {
        val resDir = file("src/main/res")
        if (resDir.exists()) {
            resDir.walkTopDown().forEach { resource ->
                if (resource.isFile && !resource.name.matches(Regex("^[a-z].*"))) {
                    val cleanName = resource.name.replace(Regex("^[^a-zA-Z]+"), "").lowercase()
                    if (cleanName.isNotEmpty() && cleanName != resource.name) {
                        val target = File(resource.parent, cleanName)
                        if (resource.renameTo(target)) {
                            println("Renamed resource '${resource.name}' to '${target.name}'")
                        }
                    }
                }
            }
        }
    }
}

tasks.named("preBuild") {
    dependsOn("sanitizeResourceNames")
}
