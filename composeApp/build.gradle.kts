import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("multiplatform") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
}

group = "com.kuva"
version = "1.4.2"

kotlin {
    // Windows (and Linux/macOS) run on the JVM Ã¢â‚¬â€ same UI code from commonMain
    jvm()

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.materialIconsExtended)
                implementation(compose.components.resources)
                // KMP-ready androidx: lifecycle + navigation + datastore
                implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
                implementation("org.jetbrains.androidx.navigation:navigation-compose:2.8.0-alpha10")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
            }
        }
        val jvmMain by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
                // vendored jars (Maven unreachable): org.json, zxing, okhttp, sqlite
                implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar"))))
            }
        }
    }
}

compose.desktop {
    application {
        mainClass = (findProperty("mainClass") as String?) ?: "com.kuva.desktop.MainKt"  // PATCH 065: -PmainClass override for diagnostics
        nativeDistributions {
        // 076: pkg-resources removed - duplicate of resources/engines (57MB saved)
    modules("java.sql", "jdk.unsupported")
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "KUVA VPN"
            packageVersion = "1.4.2"
            windows {
                iconFile.set(project.file("icons/kuva.ico"))
                // PATCH 058: shortcuts always created on install (jpackage MSI
                // has no per-install checkboxes - replaces desktop-shortcut option)
                menu = true
                menuGroup = "KUVAVpn"
                shortcut = true
            }
        }
    }
}

