plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Game translation packs, AI model list and glossary from CouchSubs (git submodule, AGPL-3.0).
val couchsubsResources = rootProject.file("third_party/couchsubs/core/Sources/CouchSubsCore/Resources")
val couchsubsAssets = layout.buildDirectory.dir("generated/couchsubs-assets")
val copyCouchSubsAssets by tasks.registering(Sync::class) {
    from(couchsubsResources) { include("packs/*.json.gz", "ai-models.json", "glossary-en-tr.json") }
    // The LG TV app package made by scripts/package-tv.sh (CouchSubs tv-webos, LG ares-package).
    from(rootProject.file("build/tv-app")) { include("couchsubs-lg.ipk", "tv-packages.properties"); into("tv") }
    into(couchsubsAssets)
    doFirst {
        check(couchsubsResources.resolve("packs").isDirectory) {
            "CouchSubs sources missing. Run: git submodule update --init --depth 1 third_party/couchsubs"
        }
    }
}

// CI run number becomes the version code, so every new APK installs over the previous one.
val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "com.ozkan.altyazi"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.golf.pstranslateplay"
        minSdk = 28
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.1.$buildNumber"
        // Only ship the app's own UI languages (drops unused library translations).
        resourceConfigurations += listOf("en", "tr", "th")
        // Every Android 16 tablet is 64-bit ARM; shipping one ABI cuts the ML Kit native libraries by ~75%.
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_static", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
            }
        }
    }

    // PS5 Remote Play: chiaki-ng's protocol library (git submodule) plus a small JNI bridge.
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // Fixed signing key: every CI build is signed identically, so updates never require an uninstall.
    signingConfigs {
        create("sideload") {
            storeFile = rootProject.file("keystore/sideload.jks")
            storePassword = "altyazi-sideload"
            keyAlias = "altyazi"
            keyPassword = "altyazi-sideload"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("sideload")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            signingConfig = signingConfigs.getByName("sideload")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }

    sourceSets {
        getByName("main").assets.srcDir(couchsubsAssets)
    }

    testOptions {
        unitTests.all {
            // CouchSubs' pack tests also run against the real packs when they are available.
            it.systemProperty("couchsubs.packs", couchsubsResources.resolve("packs").absolutePath)
            it.maxHeapSize = "2g"
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    packaging {
        resources { excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/OSGI-INF/MANIFEST.MF") }
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.animation:animation")

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    val camerax = "1.4.2"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.concurrent:concurrent-futures-ktx:1.2.0")

    // On-device OCR (model bundled in the APK) and offline translation
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:translate:17.0.3")

    // Optional offline AI translation: Gemma 4 E2B on LiteRT-LM (GPU with CPU fallback)
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.19.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    testImplementation("junit:junit:4.13.2")
    // Android's org.json is a stub in local unit tests; CouchSubs' parsers need the real one.
    testImplementation("org.json:json:20240303")
    testImplementation("org.bouncycastle:bcpkix-jdk18on:1.79")

    // TV app installation over LG Developer Mode SSH (mwiede/jsch, BSD).
    implementation("com.github.mwiede:jsch:0.2.25")
}

tasks.named("preBuild") { dependsOn(copyCouchSubsAssets) }
