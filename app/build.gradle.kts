plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Clé de signature partagée (créée automatiquement par GitHub Actions au premier build).
// Elle permet d'installer les nouvelles versions par-dessus l'ancienne sans désinstaller.
val sharedKeystore = rootProject.file("keystore/ipandroidtv.jks")

android {
    namespace = "com.example.iptvplayer"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.iptvplayer"
        minSdk = 21
        targetSdk = 34
        versionCode = 2
        versionName = "2.0"
    }

    signingConfigs {
        create("shared") {
            storeFile = sharedKeystore
            storePassword = "ipandroidtv"
            keyAlias = "ipandroidtv"
            keyPassword = "ipandroidtv"
        }
    }

    buildTypes {
        getByName("debug") {
            if (sharedKeystore.exists()) {
                signingConfig = signingConfigs.getByName("shared")
            }
        }
        getByName("release") {
            isMinifyEnabled = false
            if (sharedKeystore.exists()) {
                signingConfig = signingConfigs.getByName("shared")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    val media3 = "1.4.1"
    implementation("androidx.media3:media3-common:$media3")
    implementation("androidx.media3:media3-datasource:$media3")
    implementation("androidx.media3:media3-extractor:$media3")
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.webkit:webkit:1.11.0")
}
