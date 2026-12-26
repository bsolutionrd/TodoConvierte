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
        versionCode = 5
        versionName = "1.2.0"
        ndk {
            // APK de prueba para arm64 (S25+ y la gran mayoría de teléfonos actuales).
            abiFilters += "arm64-v8a"
        }
    }

    // Firma release desde variables de entorno (GitHub Secrets en CI).
    // Sin las variables, la configuración no rompe: assembleDebug sigue
    // funcionando y release queda sin firmar.
    signingConfigs {
        create("release") {
            val ksPath = System.getenv("KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Sin minify por ahora: no arriesgar FFmpeg/PdfBox con R8.
            isMinifyEnabled = false
            if (!System.getenv("KEYSTORE_PATH").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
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
    // ML Kit: OCR con modelo incluido en el APK (offline desde el inicio).
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // ML Kit vía Play Services: quitar fondo y escáner de documentos.
    // El modelo/UI se descarga la primera vez; después funciona offline.
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    // Actualización dentro de la app sin librerías extra: Notification.Builder,
    // JobScheduler y un ContentProvider propio (ApkProvider).
}
