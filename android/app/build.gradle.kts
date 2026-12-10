plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.sahakarya"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.sahakarya"
        minSdk = 30
        targetSdk = 35
        versionCode = 8
        versionName = "0.6.0"
    }

    // Release signing comes from environment variables (GitHub Secrets in CI), never from the repo.
    // Without them, release builds fall back to the debug key so anyone can build and try the app.
    val keystorePath = System.getenv("SAHAKARYA_KEYSTORE")
    signingConfigs {
        if (keystorePath != null && file(keystorePath).exists()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("SAHAKARYA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SAHAKARYA_KEY_ALIAS")
                keyPassword = System.getenv("SAHAKARYA_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}
