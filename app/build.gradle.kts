plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Numéro du build GitHub Actions (= numéro du tag build-N de la release)
val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
// Clé de signature partagée (créée automatiquement par GitHub Actions au premier build).
val sharedKeystore = rootProject.file("keystore/ipandroidtv.jks")

android {
    namespace = "com.example.iptvplayer"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.iptvplayer"
        minSdk = 21
        targetSdk = 34
 versionCode = buildNumber
 // Version alpha (appli privée)
 versionName = "alpha-$buildNumber"
        buildConfigField("int", "BUILD_NUMBER", buildNumber.toString())
        manifestPlaceholders["appLabel"] = "IPAndroidTV"
        manifestPlaceholders["appIcon"] = "@drawable/ic_launcher"
        vectorDrawables.useSupportLibrary = true
    }

    // Deux applis séparées : Android TV et téléphone / tablette (même nom : IPAndroidTV)
    flavorDimensions += "device"
    productFlavors {
        create("tv") {
     // garde l'identifiant actuel -> met à jour l'appli déjà installée sur la TV
     dimension = "device"
 }
        create("mobile") {
     dimension = "device"
     // identifiant interne différent (invisible) pour pouvoir installer les deux
     applicationIdSuffix = ".mobile"
     // logo (PNG générés depuis logo/logo.svg par GitHub Actions)
            manifestPlaceholders["appIcon"] = "@mipmap/ic_logo"
 }
    }

    signingConfigs {
 if (sharedKeystore.exists()) {
     create("shared") {
         storeFile = sharedKeystore
  storePassword = "ipandroidtv"
  keyAlias = "ipandroidtv"
         keyPassword = "ipandroidtv"
     }
 }
    }

    buildTypes {
        getByName("debug") {
     if (sharedKeystore.exists()) signingConfig = signingConfigs.getByName("shared")
        }
        getByName("release") {
     isMinifyEnabled = false
     if (sharedKeystore.exists()) signingConfig = signingConfigs.getByName("shared")
 }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
 targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    // Interface native
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Lecteur vidéo
    val media3 = "1.4.1"
    implementation("androidx.media3:media3-common:$media3")
    implementation("androidx.media3:media3-datasource:$media3")
    implementation("androidx.media3:media3-extractor:$media3")
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")

    // QR code de l'écran « Ajouter avec mon téléphone »
    implementation("com.google.zxing:core:3.5.3")
}
