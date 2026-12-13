import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Geheime Werte aus local.properties (wird nicht in Git gespeichert)
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// Fortlaufende Versionsnummer: Sunflix 1.0, 1.1, 1.2 … (build.bat zählt nach jedem erfolgreichen Build hoch)
val buildNumber: Int = Properties().apply {
    val f = rootProject.file("version.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}.getProperty("nextBuild", "0").trim().toInt().let { local ->
    // Auf GitHub Actions gibt der Workflow die fortlaufende Nummer vor;
    // lokal kann sunflix.build in local.properties gesetzt werden, damit Updates über GitHub-Releases installierbar bleiben
    System.getenv("SUNFLIX_BUILD")?.toIntOrNull()
        ?: localProps.getProperty("sunflix.build")?.trim()?.toIntOrNull()
        ?: local
}

android {
    namespace = "com.example.sunflix"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.sunflix"
        // Nur ARM (Handys, Tablets, Android-TV) – halbiert die APK (VLC-Bibliotheken)
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        minSdk = 29
        targetSdk = 37
        versionCode = buildNumber + 1
        versionName = "1.$buildNumber"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "UPDATE_TOKEN", "\"${localProps.getProperty("github.update.token", "")}\"")
        buildConfigField("String", "GITHUB_REPO", "\"danielheise78-beep/sunflix\"")
        buildConfigField("String", "OPENROUTER_KEY", "\"${localProps.getProperty("openrouter.key", "")}\"")
        buildConfigField("String", "ANTHROPIC_KEY", "\"${localProps.getProperty("anthropic.key", "")}\"")
    }

    // Fester Signaturschlüssel (vom PC übernommen) – so lassen sich GitHub-Builds über die
    // installierte App drüberinstallieren, ohne Deinstallation und Datenverlust
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("keystore/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        // Ausgeliefert wird die optimierte Release-Version (viel flüssiger als Debug),
        // signiert mit demselben Schlüssel – Updates lassen sich weiter drüberinstallieren
        release {
            signingConfig = signingConfigs.getByName("debug")
            // Kein R8-Verkleinern (hat Klassen entfernt → Absturz beim Start). Schnell ist die
            // Release-Version trotzdem: nicht „debuggable“, dadurch volle ART-Optimierung.
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    // Native Bibliotheken komprimiert in die APK – deutlich kleinerer Download
    packaging {
        jniLibs { useLegacyPackaging = true }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    // Vorkompilierte Profile von Compose & Co. installieren → flüssigeres Scrollen von Anfang an
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    // X-Ray: Gesichtserkennung auf dem Gerät
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("org.tensorflow:tensorflow-lite:2.16.1")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // Hintergrund: neue Filme melden, Widget aktualisieren
    implementation(libs.androidx.work.runtime.ktx)
    // Farben aus dem Cover für die Detailseite
    implementation(libs.androidx.palette.ktx)
    // Normale Wiedergabe (direkt oder HLS-Transcoding vom Emby-Server)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    // VLC-Engine: DVD-/Blu-ray-Menüs aus ISO-Dateien
    implementation(libs.libvlc.all)
    // Cover und Hintergrundbilder
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}