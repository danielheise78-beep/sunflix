import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.2.10"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
    id("org.jetbrains.compose") version "1.9.0"
}

// Version kommt aus dem GitHub-Workflow (-PappVersion=1.N)
val appVersion = (findProperty("appVersion") as String?) ?: "1.0"

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("org.json:json:20240303")
}

kotlin { jvmToolchain(21) }

// Versionsnummer als Konstante in den Code
val genVersion by tasks.registering {
    val out = layout.buildDirectory.dir("generated/version")
    val v = appVersion
    inputs.property("v", v)
    outputs.dir(out)
    doLast {
        val f = out.get().file("sunflix/Version.kt").asFile
        f.parentFile.mkdirs()
        f.writeText("package sunflix\n\nconst val APP_VERSION = \"$v\"\n")
    }
}
kotlin.sourceSets.getByName("main").kotlin.srcDir(genVersion)

compose.desktop {
    application {
        mainClass = "sunflix.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Sunflix"
            packageVersion = appVersion.split(".").let { p -> "${p.getOrElse(0) { "1" }}.${p.getOrElse(1) { "0" }}.0" }
            description = "Sunflix – Emby/Jellyfin-Client für Windows"
            vendor = "Sunflix"
            includeAllModules = true
            windows {
                menu = true
                menuGroup = "Sunflix"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "6a1f3c2e-8d4b-4b8e-9a51-5f2c7e0d9b13"
                iconFile.set(project.file("icon.ico"))
            }
        }
    }
}
