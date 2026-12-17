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

data class DesktopEditionBuildSpec(
    val editionId: String,
    val packageName: String,
    val description: String,
    val vendor: String,
    val menuGroup: String,
    val upgradeUuid: String,
    val icoPath: String,
    val extraResourcesDir: String? = null
)

val desktopEditions = mapOf(
    "standard" to DesktopEditionBuildSpec(
        editionId = "standard",
        packageName = "SafeSearch",
        description = "SafeSearch - Local File Search and Indexer",
        vendor = "FastFileSearch",
        menuGroup = "SafeSearch",
        upgradeUuid = "8f4b2a9d-3e1c-4c7f-9b2a-5d6e7f8a9b0c",
        icoPath = "src/main/resources/icon.ico",
        extraResourcesDir = null
    ),
    "militaryPolice" to DesktopEditionBuildSpec(
        editionId = "militaryPolice",
        packageName = "MilitaryPoliceSearch",
        description = "Military Police M.E.4 - Local File Search and Indexer",
        vendor = "AlHussein",
        menuGroup = "MilitaryPoliceSearch",
        upgradeUuid = "c7e3b4a1-9f28-4d62-a519-3b8e0d4f7c12",
        icoPath = "src/editions/militaryPolice/resources/icon_mp.ico",
        extraResourcesDir = "src/editions/militaryPolice/resources"
    )
)

val requestedEdition = (findProperty("edition") as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: "standard"
val activeEdition = desktopEditions[requestedEdition]
    ?: throw GradleException(
        "Unknown desktop edition '$requestedEdition'. Supported editions: ${desktopEditions.keys.joinToString()}"
    )

val generatedEditionDir = layout.buildDirectory.dir("generated/edition/kotlin")

val generateDesktopEditionConfig by tasks.registering {
    val editionValue = activeEdition.editionId
    val outDir = generatedEditionDir
    inputs.property("editionId", editionValue)
    outputs.dir(outDir)
    doLast {
        val pkgDir = outDir.get().asFile.resolve("com/example/fastfilesearch/desktop/edition")
        pkgDir.mkdirs()
        pkgDir.resolve("ActiveDesktopEdition.kt").writeText(
            """
            package com.example.fastfilesearch.desktop.edition

            internal object ActiveDesktopEdition {
                val ID: String = "$editionValue"
            }
            """.trimIndent() + "\n",
            Charsets.UTF_8
        )
    }
}

kotlin {
    sourceSets {
        main {
            kotlin.srcDir(generateDesktopEditionConfig)
            if (activeEdition.extraResourcesDir != null) {
                resources.srcDir(activeEdition.extraResourcesDir)
            }
        }
    }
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
            packageName = activeEdition.packageName
            packageVersion = "8.0.0"
            description = activeEdition.description
            vendor = activeEdition.vendor
            includeAllModules = true

            windows {
                menuGroup = activeEdition.menuGroup
                shortcut = true
                perUserInstall = true
                upgradeUuid = activeEdition.upgradeUuid
                iconFile.set(project.file(activeEdition.icoPath))
            }
        }
    }
}
