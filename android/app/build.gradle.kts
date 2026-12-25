plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val requestedAbis = (findProperty("whisperAbis") as String?)
    ?.split(",")
    ?.map { it.trim() }
    ?.filter { it.isNotEmpty() }
    ?: listOf("arm64-v8a")

android {
    namespace = "app.whisper.messenger"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.whisper.messenger"
        minSdk = 26
        targetSdk = 35
        versionCode = (findProperty("whisperVersionCode") as String?)?.toIntOrNull() ?: 1
        versionName = (findProperty("whisperVersionName") as String?) ?: "0.2.0"

        ndk {
            abiFilters.addAll(requestedAbis)
        }
        // Strip unused AndroidX locale packs to reduce APK size.
        resourceConfigurations += listOf("id", "in", "en")
    }

    val keystorePath = System.getenv("WHISPER_KEYSTORE_PATH")
    val keystorePass = System.getenv("WHISPER_KEYSTORE_PASSWORD")
    val keyAliasName = System.getenv("WHISPER_KEY_ALIAS")
    val keyPass = System.getenv("WHISPER_KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: keystorePass
    val fixedSigning = if (
        !keystorePath.isNullOrBlank() &&
        !keystorePass.isNullOrBlank() &&
        !keyAliasName.isNullOrBlank() &&
        !keyPass.isNullOrBlank() &&
        file(keystorePath).exists()
    ) {
        signingConfigs.create("whisperFixed") {
            storeFile = file(keystorePath)
            storePassword = keystorePass
            keyAlias = keyAliasName
            keyPassword = keyPass
        }
    } else {
        null
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            isMinifyEnabled = false
            if (fixedSigning != null) {
                signingConfig = fixedSigning
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = fixedSigning ?: signingConfigs.getByName("debug")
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

    packaging {
        jniLibs {
            // Compress Rust .so inside the APK to cut standalone APK file size significantly.
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/*.version",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json"
            )
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.11.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.zxing:core:3.5.3")
}
