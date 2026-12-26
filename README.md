# TodoConvierte

Convertidor de archivos Android **100% offline**: tus archivos no salen del teléfono.
Sin registro, sin anuncios, sin permiso de internet.

## Herramientas (v1)

- Imágenes: JPG / PNG / WebP / HEIC entre sí (HEIC de entrada), Imagen a PDF
- PDF: PDF a imagen, Unir PDF, Dividir PDF, Comprimir PDF
- Comprimir foto y Comprimir video
- Audio a MP3, Video a MP3, Video a GIF

## Compilar

El APK se compila con GitHub Actions (`.github/workflows/build.yml`) en cada push a
`main` y se publica como Release en tags `v*`. El logo viaja en
`assets/logo.png.b64` y el workflow lo decodifica antes de compilar.

- Paquete: `com.todoconvierte.app` · versión 1.0.1 (2)
- minSdk 28 (decodificación HEIC nativa) · targetSdk 35 · arm64-v8a
- Kotlin, sin permiso INTERNET

## Licencias de terceros

- PdfBox-Android (Apache-2.0)
- FFmpegKit mantenido / FFmpeg (LGPL)
