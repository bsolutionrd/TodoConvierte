import Foundation
import UIKit
import PDFKit
import AVFoundation
import Vision
import ImageIO
import UniformTypeIdentifiers
import CoreImage

enum ConvertError: LocalizedError {
    case message(String)
    var errorDescription: String? {
        switch self { case .message(let m): return m }
    }
}

enum Converter {
    static var outputDir: URL {
        let base = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let dir = base.appendingPathComponent("TodoConvierte", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    static func outURL(_ base: String, _ ext: String) -> URL {
        var url = outputDir.appendingPathComponent(base).appendingPathExtension(ext)
        var n = 2
        while FileManager.default.fileExists(atPath: url.path) {
            url = outputDir.appendingPathComponent("\(base)-\(n)").appendingPathExtension(ext)
            n += 1
        }
        return url
    }

    static func baseName(_ url: URL) -> String {
        url.deletingPathExtension().lastPathComponent
    }

    static var webpOutputSupported: Bool {
        let ids = CGImageDestinationCopyTypeIdentifiers() as? [String] ?? []
        return ids.contains("org.webmproject.webp")
    }

    // MARK: - Imágenes

    static func loadImage(_ url: URL) throws -> UIImage {
        guard let data = try? Data(contentsOf: url), let img = UIImage(data: data) else {
            throw ConvertError.message("No pude leer la imagen.")
        }
        return img
    }

    static func normalized(_ image: UIImage) -> UIImage {
        if image.imageOrientation == .up { return image }
        let renderer = UIGraphicsImageRenderer(size: image.size)
        return renderer.image { _ in image.draw(in: CGRect(origin: .zero, size: image.size)) }
    }

    static func resized(_ image: UIImage, maxSide: CGFloat) -> UIImage {
        let img = normalized(image)
        let longest = max(img.size.width, img.size.height)
        guard longest > maxSide else { return img }
        let scale = maxSide / longest
        let size = CGSize(width: img.size.width * scale, height: img.size.height * scale)
        let renderer = UIGraphicsImageRenderer(size: size)
        return renderer.image { _ in img.draw(in: CGRect(origin: .zero, size: size)) }
    }

    /// format: jpg, png, heic, webp
    static func writeImage(_ image: UIImage, format: String, quality: CGFloat = 0.9, to url: URL) throws {
        let img = normalized(image)
        switch format {
        case "jpg", "jpeg":
            guard let data = img.jpegData(compressionQuality: quality) else { throw ConvertError.message("No pude crear el JPG.") }
            try data.write(to: url)
        case "png":
            guard let data = img.pngData() else { throw ConvertError.message("No pude crear el PNG.") }
            try data.write(to: url)
        case "heic", "webp":
            let type = format == "heic" ? UTType.heic.identifier : "org.webmproject.webp"
            guard let cg = img.cgImage,
                  let dest = CGImageDestinationCreateWithURL(url as CFURL, type as CFString, 1, nil) else {
                throw ConvertError.message("Este formato no está disponible en tu iPhone.")
            }
            let props: [CFString: Any] = [kCGImageDestinationLossyCompressionQuality: quality]
            CGImageDestinationAddImage(dest, cg, props as CFDictionary)
            guard CGImageDestinationFinalize(dest) else { throw ConvertError.message("No pude crear el archivo.") }
        default:
            throw ConvertError.message("Formato no soportado.")
        }
    }

    static func convertImage(_ url: URL, format: String, quality: CGFloat = 0.9) throws -> URL {
        let img = try loadImage(url)
        let ext = format == "jpeg" ? "jpg" : format
        let out = outURL(baseName(url), ext)
        try writeImage(img, format: format, quality: quality, to: out)
        return out
    }

    static func compressPhoto(_ url: URL, maxSide: CGFloat, quality: CGFloat, suffix: String) throws -> URL {
        let img = resized(try loadImage(url), maxSide: maxSide)
        let out = outURL(baseName(url) + suffix, "jpg")
        try writeImage(img, format: "jpg", quality: quality, to: out)
        return out
    }

    static func cropRotate(_ url: URL, degrees: Int, ratio: String) throws -> URL {
        var img = normalized(try loadImage(url))
        if degrees % 360 != 0, let cg = img.cgImage {
            let rad = CGFloat(degrees % 360) * .pi / 180
            let rotated = abs(degrees % 180) == 90
            let newSize = rotated ? CGSize(width: img.size.height, height: img.size.width) : img.size
            let renderer = UIGraphicsImageRenderer(size: newSize)
            img = renderer.image { ctx in
                ctx.cgContext.translateBy(x: newSize.width / 2, y: newSize.height / 2)
                ctx.cgContext.rotate(by: rad)
                let rect = CGRect(x: -img.size.width / 2, y: -img.size.height / 2, width: img.size.width, height: img.size.height)
                ctx.cgContext.draw(cg, in: rect)
            }
            // La rotación con CGContext invierte el eje Y: se corrige volteando.
            img = flipVertical(img)
        }
        if ratio != "Libre" {
            let parts = ratio.split(separator: ":").compactMap { Double($0) }
            if parts.count == 2 {
                let target = CGFloat(parts[0] / parts[1])
                let current = img.size.width / img.size.height
                var crop = CGRect(origin: .zero, size: img.size)
                if current > target {
                    let w = img.size.height * target
                    crop = CGRect(x: (img.size.width - w) / 2, y: 0, width: w, height: img.size.height)
                } else {
                    let h = img.size.width / target
                    crop = CGRect(x: 0, y: (img.size.height - h) / 2, width: img.size.width, height: h)
                }
                if let cg = img.cgImage?.cropping(to: crop) {
                    img = UIImage(cgImage: cg)
                }
            }
        }
        let out = outURL(baseName(url) + "-editada", "jpg")
        try writeImage(img, format: "jpg", quality: 0.92, to: out)
        return out
    }

    private static func flipVertical(_ image: UIImage) -> UIImage {
        guard let cg = image.cgImage else { return image }
        let renderer = UIGraphicsImageRenderer(size: image.size)
        return renderer.image { ctx in
            ctx.cgContext.translateBy(x: 0, y: image.size.height)
            ctx.cgContext.scaleBy(x: 1, y: -1)
            ctx.cgContext.draw(cg, in: CGRect(origin: .zero, size: image.size))
        }
    }

    // MARK: - Quitar fondo (Vision, iOS 17)

    static func removeBackground(_ url: URL) throws -> URL {
        let img = normalized(try loadImage(url))
        guard let cg = img.cgImage else { throw ConvertError.message("No pude leer la imagen.") }
        let request = VNGenerateForegroundInstanceMaskRequest()
        let handler = VNImageRequestHandler(cgImage: cg, options: [:])
        try handler.perform([request])
        guard let result = request.results?.first, !result.allInstances.isEmpty else {
            throw ConvertError.message("No detecté una persona u objeto principal en la foto.")
        }
        let buffer = try result.generateMaskedImage(ofInstances: result.allInstances, from: handler, croppedToInstancesExtent: false)
        let ci = CIImage(cvPixelBuffer: buffer)
        let context = CIContext()
        guard let outCG = context.createCGImage(ci, from: ci.extent) else {
            throw ConvertError.message("No pude crear la imagen sin fondo.")
        }
        let out = outURL(baseName(url) + "-sin-fondo", "png")
        try writeImage(UIImage(cgImage: outCG), format: "png", to: out)
        return out
    }

    // MARK: - OCR (Vision)

    static func ocrText(_ url: URL) throws -> String {
        let img = normalized(try loadImage(url))
        guard let cg = img.cgImage else { throw ConvertError.message("No pude leer la imagen.") }
        let request = VNRecognizeTextRequest()
        request.recognitionLevel = .accurate
        request.usesLanguageCorrection = true
        request.recognitionLanguages = ["es-ES", "en-US"]
        let handler = VNImageRequestHandler(cgImage: cg, options: [:])
        try handler.perform([request])
        let lines = (request.results ?? []).compactMap { $0.topCandidates(1).first?.string }
        if lines.isEmpty { throw ConvertError.message("No encontré texto en la foto.") }
        return lines.joined(separator: "\n")
    }

    // MARK: - PDF

    static func imagesToPDF(_ urls: [URL], name: String) throws -> URL {
        let out = outURL(name, "pdf")
        let renderer = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 612, height: 792))
        try renderer.writePDF(to: out) { ctx in
            for url in urls {
                guard let img = try? loadImage(url) else { continue }
                let page = CGRect(x: 0, y: 0, width: 612, height: 792)
                ctx.beginPage()
                let scale = min(page.width / img.size.width, page.height / img.size.height)
                let size = CGSize(width: img.size.width * scale, height: img.size.height * scale)
                let rect = CGRect(x: (page.width - size.width) / 2, y: (page.height - size.height) / 2, width: size.width, height: size.height)
                img.draw(in: rect)
            }
        }
        return out
    }

    static func pdfToImages(_ url: URL, format: String) throws -> [URL] {
        guard let doc = PDFDocument(url: url) else { throw ConvertError.message("No pude abrir el PDF.") }
        var results: [URL] = []
        for i in 0..<doc.pageCount {
            guard let page = doc.page(at: i) else { continue }
            let bounds = page.bounds(for: .mediaBox)
            let size = CGSize(width: bounds.width * 2, height: bounds.height * 2)
            let img = page.thumbnail(of: size, for: .mediaBox)
            let ext = format == "jpeg" ? "jpg" : format
            let out = outURL("\(baseName(url))-pagina-\(i + 1)", ext)
            try writeImage(img, format: format, quality: 0.9, to: out)
            results.append(out)
        }
        if results.isEmpty { throw ConvertError.message("El PDF no tiene páginas.") }
        return results
    }

    static func mergePDFs(_ urls: [URL]) throws -> URL {
        let merged = PDFDocument()
        var index = 0
        for url in urls {
            guard let doc = PDFDocument(url: url) else { continue }
            for i in 0..<doc.pageCount {
                if let page = doc.page(at: i)?.copy() as? PDFPage {
                    merged.insert(page, at: index)
                    index += 1
                }
            }
        }
        guard index > 0 else { throw ConvertError.message("No pude unir los PDF.") }
        let out = outURL("unido", "pdf")
        guard merged.write(to: out) else { throw ConvertError.message("No pude guardar el PDF unido.") }
        return out
    }

    static func splitPDF(_ url: URL) throws -> [URL] {
        guard let doc = PDFDocument(url: url) else { throw ConvertError.message("No pude abrir el PDF.") }
        var results: [URL] = []
        for i in 0..<doc.pageCount {
            guard let page = doc.page(at: i)?.copy() as? PDFPage else { continue }
            let single = PDFDocument()
            single.insert(page, at: 0)
            let out = outURL("\(baseName(url))-pagina-\(i + 1)", "pdf")
            if single.write(to: out) { results.append(out) }
        }
        if results.isEmpty { throw ConvertError.message("El PDF no tiene páginas.") }
        return results
    }

    static func compressPDF(_ url: URL) throws -> URL {
        guard let doc = PDFDocument(url: url) else { throw ConvertError.message("No pude abrir el PDF.") }
        let out = outURL(baseName(url) + "-comprimido", "pdf")
        let first = doc.page(at: 0)?.bounds(for: .mediaBox) ?? CGRect(x: 0, y: 0, width: 612, height: 792)
        let renderer = UIGraphicsPDFRenderer(bounds: first)
        try renderer.writePDF(to: out) { ctx in
            for i in 0..<doc.pageCount {
                guard let page = doc.page(at: i) else { continue }
                let bounds = page.bounds(for: .mediaBox)
                ctx.beginPage(withBounds: bounds, pageInfo: [:])
                // Render a 1.5x y recomprime como JPEG para bajar el peso.
                let size = CGSize(width: bounds.width * 1.5, height: bounds.height * 1.5)
                let img = page.thumbnail(of: size, for: .mediaBox)
                if let data = img.jpegData(compressionQuality: 0.55), let small = UIImage(data: data) {
                    small.draw(in: bounds)
                } else {
                    img.draw(in: bounds)
                }
            }
        }
        return out
    }

    static func signPDF(_ url: URL, signature: UIImage, pageChoice: String, pageNumber: Int, position: String) throws -> URL {
        guard let doc = PDFDocument(url: url), doc.pageCount > 0 else { throw ConvertError.message("No pude abrir el PDF.") }
        let target: Int
        switch pageChoice {
        case "Primera": target = 0
        case "Última": target = doc.pageCount - 1
        default: target = min(max(pageNumber - 1, 0), doc.pageCount - 1)
        }
        let out = outURL(baseName(url) + "-firmado", "pdf")
        let first = doc.page(at: 0)?.bounds(for: .mediaBox) ?? CGRect(x: 0, y: 0, width: 612, height: 792)
        let renderer = UIGraphicsPDFRenderer(bounds: first)
        try renderer.writePDF(to: out) { ctx in
            for i in 0..<doc.pageCount {
                guard let page = doc.page(at: i) else { continue }
                let bounds = page.bounds(for: .mediaBox)
                ctx.beginPage(withBounds: bounds, pageInfo: [:])
                let size = CGSize(width: bounds.width * 2, height: bounds.height * 2)
                page.thumbnail(of: size, for: .mediaBox).draw(in: bounds)
                if i == target {
                    let w: CGFloat = 180
                    let h = w * signature.size.height / max(signature.size.width, 1)
                    let x: CGFloat
                    switch position {
                    case "Abajo izquierda": x = 36
                    case "Abajo centro": x = (bounds.width - w) / 2
                    default: x = bounds.width - w - 36
                    }
                    signature.draw(in: CGRect(x: x, y: bounds.height - h - 36, width: w, height: h))
                }
            }
        }
        return out
    }

    // MARK: - GIF

    static func writeGIF(frames: [CGImage], delay: Double, to url: URL) throws {
        guard let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.gif.identifier as CFString, frames.count, nil) else {
            throw ConvertError.message("No pude crear el GIF.")
        }
        let gifProps: [CFString: Any] = [kCGImagePropertyGIFDictionary: [kCGImagePropertyGIFLoopCount: 0]]
        CGImageDestinationSetProperties(dest, gifProps as CFDictionary)
        let frameProps: [CFString: Any] = [kCGImagePropertyGIFDictionary: [kCGImagePropertyGIFDelayTime: delay]]
        for frame in frames {
            CGImageDestinationAddImage(dest, frame, frameProps as CFDictionary)
        }
        guard CGImageDestinationFinalize(dest) else { throw ConvertError.message("No pude crear el GIF.") }
    }

    static func gifFromPhotos(_ urls: [URL], secondsPerPhoto: Double) throws -> URL {
        var frames: [CGImage] = []
        for url in urls {
            let img = resized(try loadImage(url), maxSide: 640)
            if let cg = img.cgImage { frames.append(cg) }
        }
        guard frames.count > 1 else { throw ConvertError.message("Elige al menos 2 fotos.") }
        let out = outURL("gif-desde-fotos", "gif")
        try writeGIF(frames: frames, delay: secondsPerPhoto, to: out)
        return out
    }

    static func gifFromVideo(_ url: URL) async throws -> URL {
        let asset = AVURLAsset(url: url)
        let duration = try await asset.load(.duration).seconds
        guard duration > 0 else { throw ConvertError.message("No pude leer el video.") }
        let total = min(duration, 30.0)
        let fps = 8.0
        let count = max(2, Int(total * fps))
        let generator = AVAssetImageGenerator(asset: asset)
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSize(width: 480, height: 480)
        generator.requestedTimeToleranceBefore = .zero
        generator.requestedTimeToleranceAfter = CMTime(seconds: 0.2, preferredTimescale: 600)
        var frames: [CGImage] = []
        for i in 0..<count {
            let t = CMTime(seconds: total * Double(i) / Double(count), preferredTimescale: 600)
            if let cg = try? generator.copyCGImage(at: t, actualTime: nil) {
                frames.append(cg)
            }
        }
        guard frames.count > 1 else { throw ConvertError.message("No pude sacar imágenes del video.") }
        let out = outURL(baseName(url), "gif")
        try writeGIF(frames: frames, delay: 1.0 / fps, to: out)
        return out
    }

    // MARK: - Audio / video (AVFoundation)

    static func export(_ url: URL, preset: String, ext: String, suffix: String,
                       timeRange: CMTimeRange? = nil, fileType: AVFileType) async throws -> URL {
        let asset = AVURLAsset(url: url)
        guard let session = AVAssetExportSession(asset: asset, presetName: preset) else {
            throw ConvertError.message("No pude preparar la conversión.")
        }
        let out = outURL(baseName(url) + suffix, ext)
        session.outputURL = out
        session.outputFileType = fileType
        session.shouldOptimizeForNetworkUse = true
        if let timeRange { session.timeRange = timeRange }
        await withCheckedContinuation { (cont: CheckedContinuation<Void, Never>) in
            session.exportAsynchronously { cont.resume() }
        }
        if session.status == .completed {
            return out
        }
        throw ConvertError.message(session.error?.localizedDescription ?? "La conversión falló.")
    }

    static func compressVideoWhatsApp(_ url: URL) async throws -> URL {
        try await export(url, preset: AVAssetExportPreset1280x720, ext: "mp4",
                         suffix: "-whatsapp", fileType: .mp4)
    }

    static func compressVideo(_ url: URL, preset: String) async throws -> URL {
        try await export(url, preset: preset, ext: "mp4", suffix: "-comprimido", fileType: .mp4)
    }

    static func videoToAudio(_ url: URL) async throws -> URL {
        try await export(url, preset: AVAssetExportPresetAppleM4A, ext: "m4a",
                         suffix: "", fileType: .m4a)
    }

    static func audioToM4A(_ url: URL) async throws -> URL {
        try await export(url, preset: AVAssetExportPresetAppleM4A, ext: "m4a",
                         suffix: "-convertido", fileType: .m4a)
    }

    static func trim(_ url: URL, start: Double, end: Double, isVideo: Bool) async throws -> URL {
        let asset = AVURLAsset(url: url)
        let duration = try await asset.load(.duration).seconds
        let s = max(0, start)
        let e = end > s ? min(end, duration) : duration
        guard e > s else { throw ConvertError.message("Revisa los segundos de inicio y fin.") }
        let range = CMTimeRange(start: CMTime(seconds: s, preferredTimescale: 600),
                                end: CMTime(seconds: e, preferredTimescale: 600))
        if isVideo {
            return try await export(url, preset: AVAssetExportPresetHighestQuality, ext: "mp4",
                                    suffix: "-recortado", timeRange: range, fileType: .mp4)
        }
        return try await export(url, preset: AVAssetExportPresetAppleM4A, ext: "m4a",
                                suffix: "-recortado", timeRange: range, fileType: .m4a)
    }

    static func duration(of url: URL) async -> Double {
        let asset = AVURLAsset(url: url)
        return (try? await asset.load(.duration).seconds) ?? 0
    }

    static func fileSize(_ url: URL) -> String {
        let bytes = (try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? NSNumber)?.int64Value ?? 0
        return ByteCountFormatter.string(fromByteCount: bytes, countStyle: .file)
    }
}
