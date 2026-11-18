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
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    // Eingebauter Player: libVLC über vlcj
    implementation("uk.co.caprica:vlcj:4.7.0")
}

kotlin { jvmToolchain(21) }

// ---- Gemeinsamer Code mit der Android-App ----
// Alles außer den Android-spezifischen Teilen wird übernommen; Windows liefert dafür eigene Versionen.
val androidSrc = rootDir.resolve("../app/src/main/java/com/example/sunflix")
val syncShared by tasks.registering(Sync::class) {
    from(androidSrc) {
        exclude(
            "MainActivity.kt", "widget/**", "player/**",
            "data/Downloads.kt", "data/Updater.kt", "data/BackgroundSync.kt", "data/Platform.kt", "data/FaceId.kt", "data/CodecSupport.kt",
            "ui/Visuals.kt", "ui/Voice.kt", "ui/Splash.kt",
        )
        into("com/example/sunflix")
    }
    from(androidSrc.resolve("player/PlaybackReporter.kt")) { into("com/example/sunflix/player") }
    into(layout.buildDirectory.dir("generated/shared"))
}
val syncRes by tasks.registering(Sync::class) {
    from(rootDir.resolve("../app/src/main/res/raw/sunflix_intro.wav"))
    into(layout.buildDirectory.dir("generated/sharedRes"))
}

// BuildConfig wie bei Android (Schlüssel kommen aus den GitHub-Secrets)
val genBuildConfig by tasks.registering {
    val out = layout.buildDirectory.dir("generated/buildconfig")
    val v = appVersion
    val orKey = providers.environmentVariable("OPENROUTER_KEY").orElse("").get()
    val anKey = providers.environmentVariable("ANTHROPIC_KEY").orElse("").get()
    inputs.property("a", anKey.hashCode())
    val upToken = providers.environmentVariable("UPDATE_TOKEN").orElse("").get()
    inputs.property("v", v)
    inputs.property("k", orKey.hashCode())
    inputs.property("u", upToken.hashCode())
    outputs.dir(out)
    doLast {
        val f = out.get().file("com/example/sunflix/BuildConfig.kt").asFile
        f.parentFile.mkdirs()
        f.writeText(
            """
            |package com.example.sunflix
            |
            |object BuildConfig {
            |    const val DEBUG = false
            |    const val APPLICATION_ID = "com.example.sunflix"
            |    const val VERSION_NAME = "$v"
            |    const val VERSION_CODE = ${v.substringAfter('.').toIntOrNull() ?: 0}
            |    const val OPENROUTER_KEY = "$orKey"
            |    const val ANTHROPIC_KEY = "$anKey"
            |    const val UPDATE_TOKEN = "$upToken"
            |    const val GITHUB_REPO = "danielheise78-beep/sunflix"
            |}
            |""".trimMargin()
        )
        val g = out.get().file("sunflix/Version.kt").asFile
        g.parentFile.mkdirs()
        g.writeText("package sunflix\n\nconst val APP_VERSION = \"$v\"\n")
    }
}
kotlin.sourceSets.getByName("main").kotlin.srcDir(syncShared)
kotlin.sourceSets.getByName("main").kotlin.srcDir(genBuildConfig)
sourceSets.getByName("main").resources.srcDir(syncRes)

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
            // libVLC (wird im GitHub-Workflow nach resources/windows/vlc geladen)
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))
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
