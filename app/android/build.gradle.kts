import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
android {
    namespace = "dev.waremake.app"
    compileSdk = 35
    ndkVersion = "26.3.11579264"
    defaultConfig {
        applicationId = "dev.waremake.app"
        minSdk = 29          // MediaRecorder OGG/Opus ab API 29
        targetSdk = 35
        versionCode = 23
        versionName = "alpha2.3"
        ndk { abiFilters += listOf("arm64-v8a") }
        externalNativeBuild { cmake { cppFlags += "-std=c++17"; arguments += "-DANDROID_STL=c++_shared" } }
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    // Release signing: reads ../keystore.properties (app/keystore.properties, never committed).
    // Keys: storeFile, storePassword, keyAlias, keyPassword. Without the file the debug key is used.
    val ksProps = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }
    signingConfigs {
        create("release") {
            if (ksProps != null) {
                storeFile = file(ksProps.getProperty("storeFile").replace("~", System.getProperty("user.home")))
                storePassword = ksProps.getProperty("storePassword")
                keyAlias = ksProps.getProperty("keyAlias")
                keyPassword = ksProps.getProperty("keyPassword")
            } else initWith(getByName("debug"))
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            isDebuggable = false  // Alpha: aus für flüssige UI (debuggable = kein AOT). Logs/DB-Sicherung über externen App-Ordner
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    androidResources { noCompress += listOf("zip") }
    packaging { jniLibs { useLegacyPackaging = true } }
}
dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.11.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    // Phase 2 Design
    implementation("dev.chrisbanes.haze:haze:1.1.1")          // Glas (Hintergrund-Blur)
    implementation("androidx.palette:palette-ktx:1.0.0")       // Chat-Farbe aus Profilbild
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")   // Compose-Baseline-Profile → flüssig ab dem ersten Start
}
