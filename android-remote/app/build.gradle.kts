plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "pt.cinema.remote"
    compileSdk = 35

    defaultConfig {
        applicationId = "pt.cinema.remote"
        minSdk = 26
        targetSdk = 35
        versionCode = 15
        versionName = "2.7.4"
    }

    // Chave de assinatura fixa (só para uso pessoal), para que cada nova versão
    // compilada no GitHub se instale por cima da anterior sem perder o emparelhamento.
    signingConfigs {
        getByName("debug") {
            storeFile = file("cinema-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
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
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
