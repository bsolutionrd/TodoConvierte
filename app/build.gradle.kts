plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.todoconvierte.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.todoconvierte.app"
        // minSdk 28: decodificación HEIC/HEIF nativa (Android 9+) y MediaCodec moderno.
        minSdk = 28
        targetSdk = 35
        versionCode = 3
        versionName = "1.1.0"
        ndk {
            // APK de prueba para arm64 (S25+ y la gran mayoría de teléfonos actuales).
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // Unir / dividir / recomprimir PDF (Apache-2.0, Maven Central).
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // FFmpeg offline: MP3 (libmp3lame), GIF y compresión de video.
    // El FFmpegKit original fue retirado de Maven Central en 2025; este es el
    // fork mantenido con la misma API (com.arthenica.ffmpegkit).
    implementation("dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.7")
    // Actualización dentro de la app: FileProvider + notificaciones (core)
    // y comprobación diaria en segundo plano (WorkManager).
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.work:work-runtime:2.9.1")
}
