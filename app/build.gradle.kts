plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.samuel.escudo"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.samuel.escudo"
        minSdk = 29          // Android 10 o más nuevo
        targetSdk = 35
        versionCode = 3
        versionName = "3.0"
    }

    // Llave de firma fija para que las actualizaciones se instalen encima.
    // Es una llave de prueba (está en el proyecto). Antes de compartir la app con mucha gente,
    // conviene cambiarla por una privada guardada en los "Secrets" de GitHub.
    signingConfigs {
        create("compartida") {
            storeFile = file("escudo.keystore")
            storePassword = "escudo123"
            keyAlias = "escudo"
            keyPassword = "escudo123"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("compartida")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("compartida")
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

// Sin librerías externas: solo Android y Kotlin.
