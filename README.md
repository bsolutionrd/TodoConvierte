# TodoConvierte

Convertidor de archivos para Android e iPhone con **conversiones 100% offline**: tus archivos
no salen del teléfono. Sin registro y sin anuncios.

Desde la 1.1.0 la app puede avisarte con una notificación cuando haya una
versión nueva, mostrarte las novedades y actualizarse dentro de la app. La
conexión se usa **solo** para consultar y descargar la actualización desde
GitHub Releases; se puede desactivar en Ajustes.

## Descargar TodoConvierte

<p align="center">
  <a href="https://github.com/bsolutionrd/TodoConvierte/releases/download/v1.2.0/TodoConvierte-1.2.0.apk"><img src="https://img.shields.io/badge/Descargar_para_Android-APK_1.2.0-00B36B?style=for-the-badge&logo=android&logoColor=white" alt="Descargar TodoConvierte para Android"></a>
  <a href="https://github.com/bsolutionrd/TodoConvierte/releases/download/ios-v1.2.0/TodoConvierte-1.2.0.ipa"><img src="https://img.shields.io/badge/Descargar_para_iPhone-IPA_1.2.0-16233F?style=for-the-badge&logo=apple&logoColor=white" alt="Descargar TodoConvierte para iPhone"></a>
</p>

<p align="center">
  <img src="https://img.shields.io/github/downloads/bsolutionrd/TodoConvierte/v1.2.0/total?style=flat-square&label=Descargas%20Android&color=00B36B" alt="Descargas Android">
  <img src="https://img.shields.io/github/downloads/bsolutionrd/TodoConvierte/ios-v1.2.0/total?style=flat-square&label=Descargas%20iPhone&color=16233F" alt="Descargas iPhone">
  <img src="https://img.shields.io/github/downloads/bsolutionrd/TodoConvierte/total?style=flat-square&label=Descargas%20totales&color=3556D4" alt="Descargas totales">
</p>

| Plataforma | Versión | Descarga | Notas |
|---|---|---|---|
| Android | 1.2.0 | [TodoConvierte-1.2.0.apk](https://github.com/bsolutionrd/TodoConvierte/releases/download/v1.2.0/TodoConvierte-1.2.0.apk) | APK firmado, se actualiza dentro de la app |
| iPhone | 1.2.0 | [TodoConvierte-1.2.0.ipa](https://github.com/bsolutionrd/TodoConvierte/releases/download/ios-v1.2.0/TodoConvierte-1.2.0.ipa) | IPA sin firmar, para instalar con certificado (AltStore / Sideloadly) |

Web oficial: [todoconvierte.perezsystems.com](https://todoconvierte.perezsystems.com) · Todas las versiones: [Releases](https://github.com/bsolutionrd/TodoConvierte/releases)

## Herramientas

- Imágenes: JPG / PNG / WebP / HEIC entre sí (HEIC de entrada), Imagen a PDF,
  convertir por lotes, recortar y girar foto, quitar fondo (PNG transparente),
  foto a texto (OCR offline)
- PDF: PDF a imagen, Unir PDF, Dividir PDF, Comprimir PDF,
  escanear documento a PDF con la cámara, firmar PDF
- Comprimir foto, Comprimir video y Comprimir para WhatsApp
- Audio a MP3, Video a MP3, Video a GIF, GIF desde fotos, recortar audio/video
- Compartir a TodoConvierte desde Galería, WhatsApp, etc.

Nota: quitar fondo y el escáner usan ML Kit vía Google Play Services: el
modelo se descarga la primera vez y después funciona sin internet. El OCR
lleva el modelo incluido en la app.

## Compilar

El APK se compila con GitHub Actions (`.github/workflows/build.yml`) en cada push a
`main` y se publica como Release en tags `v*`. El logo viaja en
`assets/logo.png.b64` y el workflow lo decodifica antes de compilar.

- Paquete: `com.todoconvierte.app` · versión 1.2.0 (5)
- minSdk 28 (decodificación HEIC nativa) · targetSdk 35 · arm64-v8a
- Kotlin; INTERNET solo para actualizaciones desde GitHub (conversiones offline)

## Licencias de terceros

- PdfBox-Android (Apache-2.0)
- ML Kit (Google): OCR, segmentación de sujeto y escáner de documentos
- FFmpegKit mantenido / FFmpeg (LGPL)

## iPhone (iOS)

Versión SwiftUI en `ios/` (iOS 17+, bundle `com.todoconvierte.app`), clon de la Android con frameworks nativos: ImageIO, PDFKit, AVFoundation, Vision (quitar fondo y OCR) y VisionKit (escáner). Diferencias honestas: el audio sale en M4A (MP3 no es nativo en iOS) y no hay actualización interna como en Android.

El `.ipa` se compila en GitHub Actions con `ci/ios.yml` (copiar a `.github/workflows/ios.yml`): genera el proyecto con XcodeGen, compila sin firma y empaqueta `TodoConvierte-1.2.0.ipa`. Es un IPA **sin firmar**: se instala firmándolo con tu cuenta Apple (AltStore o Sideloadly). En tags `ios-v*` se publica en Releases.
