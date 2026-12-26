# TodoConvierte

Convertidor de archivos Android con **conversiones 100% offline**: tus archivos
no salen del teléfono. Sin registro y sin anuncios.

Desde la 1.1.0 la app puede avisarte con una notificación cuando haya una
versión nueva, mostrarte las novedades y actualizarse dentro de la app. La
conexión se usa **solo** para consultar y descargar la actualización desde
GitHub Releases; se puede desactivar en Ajustes.

## Herramientas (v1)

- Imágenes: JPG / PNG / WebP / HEIC entre sí (HEIC de entrada), Imagen a PDF
- PDF: PDF a imagen, Unir PDF, Dividir PDF, Comprimir PDF
- Comprimir foto y Comprimir video
- Audio a MP3, Video a MP3, Video a GIF

## Compilar

El APK se compila con GitHub Actions (`.github/workflows/build.yml`) en cada push a
`main` y se publica como Release en tags `v*`. El logo viaja en
`assets/logo.png.b64` y el workflow lo decodifica antes de compilar.

- Paquete: `com.todoconvierte.app` · versión 1.1.1 (4)
- minSdk 28 (decodificación HEIC nativa) · targetSdk 35 · arm64-v8a
- Kotlin; INTERNET solo para actualizaciones desde GitHub (conversiones offline)

## Licencias de terceros

- PdfBox-Android (Apache-2.0)
- FFmpegKit mantenido / FFmpeg (LGPL)
