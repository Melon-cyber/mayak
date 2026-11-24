import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.efir.listen"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "app.efir.listen"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "0.2.1"
    }
    // One signing key for every build, so updates install over the app with its data.
    // keystore.properties (not in Git) points to the key; without it the standard debug key of this computer is used.
    val signingProps = Properties().apply {
        val source = rootProject.file("keystore.properties")
        if (source.exists()) source.inputStream().use { stream -> load(stream) }
    }
    signingConfigs {
        create("efir") {
            storeFile = signingProps.getProperty("storeFile")?.let { path -> rootProject.file(path) } ?: file("${System.getProperty("user.home")}/.android/debug.keystore")
            storePassword = signingProps.getProperty("storePassword") ?: "android"
            keyAlias = signingProps.getProperty("keyAlias") ?: "androiddebugkey"
            keyPassword = signingProps.getProperty("keyPassword") ?: "android"
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("efir") }
        getByName("release") {
            signingConfig = signingConfigs.getByName("efir")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.media3:media3-exoplayer:1.9.4")
    implementation("androidx.media3:media3-session:1.9.4")
    implementation("androidx.media3:media3-datasource-okhttp:1.9.4")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
}
