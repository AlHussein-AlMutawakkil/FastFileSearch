import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.kotlin.compose)
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    // Offline on-device LiteRT-LM (.litertlm / .task) runtime alongside local llama.cpp (.gguf)
    implementation("com.google.ai.edge.litertlm:litertlm-jvm:0.16.1")

    // Strictly offline local database, document parsers, and Excel exporter
    implementation(libs.sqlite.jdbc)
    implementation(libs.poi.ooxml)
    implementation(libs.poi.scratchpad)
    implementation(libs.pdfbox.jvm)
    implementation(libs.jackcess)
    implementation(libs.jna)
    implementation(libs.jna.platform)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
}

compose.desktop {
    application {
        mainClass = "com.example.fastfilesearch.desktop.MainKt"
        javaHome = javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        }.get().metadata.installationPath.asFile.absolutePath
        jvmArgs("-Dfile.encoding=UTF-8", "-Xmx2048m")

        buildTypes.release.proguard {
            isEnabled.set(false)
            configurationFiles.from(project.file("proguard-rules.pro"))
        }

        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            packageName = "SafeSearch"
            packageVersion = "6.0.0"
            description = "SafeSearch - Local File Search and Indexer"
            vendor = "FastFileSearch"
            includeAllModules = true

            windows {
                menuGroup = "SafeSearch"
                shortcut = true
                perUserInstall = true
                upgradeUuid = "8f4b2a9d-3e1c-4c7f-9b2a-5d6e7f8a9b0c"
                iconFile.set(project.file("src/main/resources/icon.ico"))
            }
        }
    }
}
