import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Optional release key: android signing values in key.properties (kept out of git).
val keyProps = Properties().apply {
    val f = rootProject.file("key.properties")
    if (f.exists()) f.inputStream().use { stream -> load(stream) }
}
val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0

android {
    namespace = "com.vipplayer.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.vipplayer.app"
        minSdk = 21 // Android 5.0: practically every phone, tablet, TV box and emulator
        targetSdk = 35
        versionCode = 100 + runNumber
        versionName = "0.4.$runNumber"
        // Only the languages the app speaks (lang.tsv): drops other languages' text from the libraries.
        resourceConfigurations += listOf("en", "fr", "ar", "iw", "he")
        // Built-in TMDB key, from the CI secret TMDB_API_KEY (empty when not set).
        val tmdb = (System.getenv("TMDB_API_KEY") ?: "").filter { it.isLetterOrDigit() || it in "._-" }
        buildConfigField("String", "TMDB_KEY", "\"$tmdb\"")
        // Built-in OpenSubtitles key (subtitles from the internet), from the CI secret OPENSUBTITLES_API_KEY.
        val subs = (System.getenv("OPENSUBTITLES_API_KEY") ?: "").filter { it.isLetterOrDigit() || it in "._-" }
        buildConfigField("String", "OPENSUBTITLES_KEY", "\"$subs\"")
        // Admin panel address, from the CI variable PANEL_URL (empty = no panel; can be set in Settings).
        val panel = (System.getenv("PANEL_URL") ?: "").trim().filter { it.isLetterOrDigit() || it in ":/._-" }
        buildConfigField("String", "PANEL_URL", "\"$panel\"")
    }

    signingConfigs {
        // A fixed test key committed to the repo, so every build installs over the last one.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (keyProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(keyProps.getProperty("storeFile"))
                storePassword = keyProps.getProperty("storePassword")
                keyAlias = keyProps.getProperty("keyAlias")
                keyPassword = keyProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    // One small APK per CPU type (most of the size is the VLC engine, built per CPU), plus a universal
    // ARM APK for first installs. In-app updates download the small one for the device (Updater).
    // ARM only: every phone and TV box (x86 emulators on Android 11+ run ARM through translation).
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/*.version",
                "/META-INF/*.kotlin_module",
                "/kotlin/**",
                "/kotlin-tooling-metadata.json",
                "DebugProbesKt.bin",
            )
        }
        jniLibs {
            // Keeps x86 libraries out of the universal APK (the splits above are ARM only).
            excludes += listOf("lib/x86/**", "lib/x86_64/**")
            // Compressed in the APK (smaller download); unpacked once at install.
            useLegacyPackaging = true
            pickFirsts += "**/libc++_shared.so"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.05.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    // Installs the startup profile (src/main/baseline-prof.txt) on sideloaded installs too,
    // so the app opens and scrolls fast from the first launch on slow TV boxes.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    // Newest versions that still run on Android 5.0 (later ones need Android 6.0).
    val media3 = "1.6.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-cast:$media3")
    implementation("androidx.tvprovider:tvprovider:1.0.0")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    implementation("androidx.appcompat:appcompat:1.7.0")

    // Second player engine (Settings > Player engine): plays what ExoPlayer cannot.
    implementation("org.videolan.android:libvlc-all:3.7.2")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // QR codes on the activation screen (pure Java, no Play services).
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // XML parser for the TV guide tests (Android has its own on the device).
    testImplementation("net.sf.kxml:kxml2:2.3.0")
}
