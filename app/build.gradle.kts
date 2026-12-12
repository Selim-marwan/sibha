import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val env = Properties().apply {
    val envFile = rootProject.file(".env")
    if (envFile.exists()) {
        envFile.inputStream().use { load(it) }
    }
}

fun envValue(key: String): String? =
    env.getProperty(key)?.takeIf { it.isNotBlank() }
        ?: System.getenv(key)?.takeIf { it.isNotBlank() }

val keystorePath = envValue("SIBHA_KEYSTORE_FILE")
val keystoreFile = keystorePath?.let {
    val candidate = File(it)
    if (candidate.isAbsolute) candidate else rootProject.file(it)
}
val hasSigning = keystoreFile?.exists() == true &&
    envValue("SIBHA_KEYSTORE_PASSWORD") != null &&
    envValue("SIBHA_KEY_ALIAS") != null &&
    envValue("SIBHA_KEY_PASSWORD") != null

android {
    namespace = "com.sibha.overlay"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.sibha.overlay"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = keystoreFile
                storePassword = envValue("SIBHA_KEYSTORE_PASSWORD")
                keyAlias = envValue("SIBHA_KEY_ALIAS")
                keyPassword = envValue("SIBHA_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        buildConfig = false
    }
}
