import SwiftUI
import UniformTypeIdentifiers
import VisionKit
import PDFKit
import AVFoundation

struct ToolView: View {
    let tool: Tool
    let palette: Palette
    @ObservedObject var history: HistoryStore
    var presetURLs: [URL] = []

    @Environment(\.dismiss) private var dismiss
    @State private var files: [URL] = []
    @State private var picking = false
    @State private var working = false
    @State private var results: [URL] = []
    @State private var errorText: String?
    @State private var ocrResult: String?
    @State private var scanning = false

    // Opciones
    @State private var format = "jpg"
    @State private var quality = "Alta"
    @State private var degrees = 0
    @State private var ratio = "Libre"
    @State private var secondsPerPhoto = 1.0
    @State private var trimStart = ""
    @State private var trimEnd = ""
    @State private var mediaDuration = 0.0
    @State private var pageChoice = "Última"
    @State private var pageNumber = "1"
    @State private var signPosition = "Abajo derecha"
    @State private var strokes: [[CGPoint]] = []
    @State private var currentStroke: [CGPoint] = []

    private var imageFormats: [String] {
        var f = ["jpg", "png", "heic"]
        if Converter.webpOutputSupported { f.append("webp") }
        return f
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text(tool.subtitle).font(.subheadline).foregroundColor(palette.muted)

                    if tool.id == "scan" {
                        Button { scanning = true } label: {
                            Label("Escanear con la cámara", systemImage: "doc.viewfinder")
                                .frame(maxWidth: .infinity).padding()
                                .background(palette.accent).foregroundColor(.white).cornerRadius(8)
                        }
                    } else {
                        Button { picking = true } label: {
                            VStack(spacing: 6) {
                                Image(systemName: "doc.badge.plus").font(.title).foregroundColor(palette.accent)
                                Text(files.isEmpty ? "Toca para elegir un archivo" : "\(files.count) archivo(s) elegido(s)")
                                    .font(.headline).foregroundColor(palette.ink)
                                ForEach(files, id: \.self) { f in
                                    Text(f.lastPathComponent).font(.caption).foregroundColor(palette.muted)
                                }
                            }
                            .frame(maxWidth: .infinity).padding(.vertical, 20)
                            .background(palette.surface)
                            .overlay(RoundedRectangle(cornerRadius: 8)
                                .strokeBorder(palette.accent, style: StrokeStyle(lineWidth: 1.5, dash: [6, 4])))
                            .cornerRadius(8)
                        }
                    }

                    options

                    if tool.id != "scan" {
                        Button { run() } label: {
                            if working {
                                ProgressView().tint(.white)
                                    .frame(maxWidth: .infinity).padding()
                            } else {
                                Text("Convertir").font(.headline)
                                    .frame(maxWidth: .infinity).padding()
                            }
                        }
                        .background(files.isEmpty || working ? palette.muted : palette.accent)
                        .foregroundColor(.white).cornerRadius(8)
                        .disabled(files.isEmpty || working)
                    }

                    if let ocrResult {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("Texto encontrado").font(.headline).foregroundColor(palette.ink)
                            Text(ocrResult).font(.body).textSelection(.enabled)
                                .padding().frame(maxWidth: .infinity, alignment: .leading)
                                .background(palette.surface).cornerRadius(8)
                            Button {
                                UIPasteboard.general.string = ocrResult
                            } label: {
                                Label("Copiar texto", systemImage: "doc.on.doc")
                            }
                        }
                    }

                    if !results.isEmpty {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("¡Listo!").font(.headline).foregroundColor(palette.ink)
                            ForEach(results, id: \.self) { url in
                                HStack {
                                    VStack(alignment: .leading) {
                                        Text(url.lastPathComponent).font(.subheadline.weight(.semibold))
                                        Text(Converter.fileSize(url)).font(.caption).foregroundColor(palette.muted)
                                    }
                                    Spacer()
                                    ShareLink(item: url) {
                                        Label("Compartir", systemImage: "square.and.arrow.up")
                                    }
                                }
                                .padding(10)
                                .overlay(RoundedRectangle(cornerRadius: 8).stroke(palette.border))
                                .cornerRadius(8)
                            }
                            Text("Guardado en Archivos › TodoConvierte")
                                .font(.caption).foregroundColor(palette.muted)
                        }
                    }

                    if let errorText {
                        Text(errorText).font(.subheadline).foregroundColor(.red)
                    }
                }
                .padding()
            }
            .background(palette.bg)
            .navigationTitle(tool.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cerrar") { dismiss() }
                }
            }
            .fileImporter(isPresented: $picking, allowedContentTypes: tool.types,
                          allowsMultipleSelection: tool.multiple) { result in
                if case .success(let urls) = result {
                    files = urls.map { copyIn($0) }
                    results = []; ocrResult = nil; errorText = nil
                    if tool.id == "trim", let first = files.first {
                        Task { mediaDuration = await Converter.duration(of: first) }
                    }
                }
            }
            .sheet(isPresented: $scanning) {
                DocumentScanner { pdfURL in
                    if let pdfURL {
                        results = [pdfURL]
                        history.add(tool.title, pdfURL.lastPathComponent)
                    }
                }
            }
            .onAppear {
                if files.isEmpty, !presetURLs.isEmpty {
                    files = presetURLs.map { copyIn($0) }
                }
            }
        }
    }

    @ViewBuilder
    private var options: some View {
        switch tool.id {
        case "image", "batch", "pdf2img":
            chipRow(title: "Convertir a", options: imageFormats.map { $0.uppercased() },
                    selected: format.uppercased()) { format = $0.lowercased() }
        case "photocompress", "videocompress":
            chipRow(title: "Calidad", options: ["Alta", "Media", "Baja"], selected: quality) { quality = $0 }
        case "crop":
            chipRow(title: "Girar", options: ["0°", "90°", "180°", "270°"],
                    selected: "\(degrees)°") { degrees = Int($0.dropLast()) ?? 0 }
            chipRow(title: "Proporción", options: ["Libre", "1:1", "4:3", "16:9"],
                    selected: ratio) { ratio = $0 }
        case "gifphotos":
            chipRow(title: "Segundos por foto", options: ["0.5", "1", "2"],
                    selected: secondsPerPhoto == 0.5 ? "0.5" : (secondsPerPhoto == 1 ? "1" : "2")) {
                secondsPerPhoto = Double($0) ?? 1
            }
        case "trim":
            VStack(alignment: .leading, spacing: 8) {
                if mediaDuration > 0 {
                    Text("Duración total: \(Int(mediaDuration)) segundos")
                        .font(.subheadline).foregroundColor(palette.muted)
                }
                HStack {
                    TextField("Inicio (seg)", text: $trimStart).keyboardType(.decimalPad)
                        .textFieldStyle(.roundedBorder)
                    TextField("Fin (seg)", text: $trimEnd).keyboardType(.decimalPad)
                        .textFieldStyle(.roundedBorder)
                }
            }
        case "sign":
            VStack(alignment: .leading, spacing: 8) {
                Text("Dibuja tu firma").font(.headline).foregroundColor(palette.ink)
                signaturePad
                Button("Borrar firma") { strokes = []; currentStroke = [] }
                chipRow(title: "Página", options: ["Primera", "Última", "Número"],
                        selected: pageChoice) { pageChoice = $0 }
                if pageChoice == "Número" {
                    TextField("Número de página", text: $pageNumber)
                        .keyboardType(.numberPad).textFieldStyle(.roundedBorder)
                }
                chipRow(title: "Posición", options: ["Abajo derecha", "Abajo izquierda", "Abajo centro"],
                        selected: signPosition) { signPosition = $0 }
            }
        default:
            EmptyView()
        }
    }

    private var signaturePad: some View {
        Canvas { ctx, _ in
            for stroke in strokes + [currentStroke] where stroke.count > 1 {
                var path = Path()
                path.move(to: stroke[0])
                for p in stroke.dropFirst() { path.addLine(to: p) }
                ctx.stroke(path, with: .color(palette.ink),
                           style: StrokeStyle(lineWidth: 3, lineCap: .round, lineJoin: .round))
            }
        }
        .frame(height: 160)
        .background(palette.surface)
        .overlay(RoundedRectangle(cornerRadius: 8).stroke(palette.border))
        .cornerRadius(8)
        .gesture(DragGesture(minimumDistance: 0)
            .onChanged { currentStroke.append($0.location) }
            .onEnded { _ in
                if currentStroke.count > 1 { strokes.append(currentStroke) }
                currentStroke = []
            })
    }

    private func chipRow(title: String, options: [String], selected: String,
                         onPick: @escaping (String) -> Void) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(.subheadline.weight(.semibold)).foregroundColor(palette.ink)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(options, id: \.self) { opt in
                        Button(opt) { onPick(opt) }
                            .padding(.horizontal, 14).padding(.vertical, 8)
                            .background(opt == selected ? palette.accent : palette.surface)
                            .foregroundColor(opt == selected ? .white : palette.ink)
                            .cornerRadius(8)
                    }
                }
            }
        }
    }

    private func copyIn(_ url: URL) -> URL {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let dest = FileManager.default.temporaryDirectory
            .appendingPathComponent(UUID().uuidString + "-" + url.lastPathComponent)
        try? FileManager.default.copyItem(at: url, to: dest)
        return FileManager.default.fileExists(atPath: dest.path) ? dest : url
    }

    private func signatureImage() -> UIImage? {
        guard !strokes.isEmpty else { return nil }
        let size = CGSize(width: 600, height: 240)
        let renderer = UIGraphicsImageRenderer(size: size)
        return renderer.image { ctx in
            ctx.cgContext.setStrokeColor(UIColor.black.cgColor)
            ctx.cgContext.setLineWidth(5)
            ctx.cgContext.setLineCap(.round)
            ctx.cgContext.setLineJoin(.round)
            // El lienzo mide ~ ancho de pantalla x 160; se escala a 600x240.
            let scaleX = size.width / 350.0
            let scaleY = size.height / 160.0
            for stroke in strokes where stroke.count > 1 {
                ctx.cgContext.move(to: CGPoint(x: stroke[0].x * scaleX, y: stroke[0].y * scaleY))
                for p in stroke.dropFirst() {
                    ctx.cgContext.addLine(to: CGPoint(x: p.x * scaleX, y: p.y * scaleY))
                }
                ctx.cgContext.strokePath()
            }
        }
    }

    private func run() {
        working = true
        errorText = nil
        results = []
        ocrResult = nil
        let input = files
        Task {
            do {
                let output = try await perform(input)
                await MainActor.run {
                    results = output
                    working = false
                    let detail = output.map { $0.lastPathComponent }.joined(separator: ", ")
                    if tool.id != "ocr" || !output.isEmpty {
                        history.add(tool.title, detail.isEmpty ? "Texto copiado" : detail)
                    }
                }
            } catch {
                await MainActor.run {
                    errorText = error.localizedDescription
                    working = false
                }
            }
        }
    }

    private func perform(_ input: [URL]) async throws -> [URL] {
        guard let first = input.first else { return [] }
        switch tool.id {
        case "image":
            return [try Converter.convertImage(first, format: format)]
        case "batch":
            var out: [URL] = []
            for url in input { out.append(try Converter.convertImage(url, format: format)) }
            return out
        case "crop":
            return [try Converter.cropRotate(first, degrees: degrees, ratio: ratio)]
        case "bgremove":
            return [try Converter.removeBackground(first)]
        case "ocr":
            let text = try Converter.ocrText(first)
            let out = Converter.outURL(Converter.baseName(first), "txt")
            try text.write(to: out, atomically: true, encoding: .utf8)
            await MainActor.run { ocrResult = text }
            return [out]
        case "img2pdf":
            return [try Converter.imagesToPDF(input, name: "imagenes")]
        case "pdf2img":
            return try Converter.pdfToImages(first, format: format)
        case "merge":
            return [try Converter.mergePDFs(input)]
        case "split":
            return try Converter.splitPDF(first)
        case "pdfcompress":
            return [try Converter.compressPDF(first)]
        case "sign":
            guard let sig = signatureImage() else {
                throw ConvertError.message("Dibuja tu firma primero.")
            }
            return [try Converter.signPDF(first, signature: sig, pageChoice: pageChoice,
                                          pageNumber: Int(pageNumber) ?? 1, position: signPosition)]
        case "photocompress":
            let (side, q): (CGFloat, CGFloat) = quality == "Alta" ? (2400, 0.85) : (quality == "Media" ? (1600, 0.75) : (1024, 0.6))
            return [try Converter.compressPhoto(first, maxSide: side, quality: q, suffix: "-comprimida")]
        case "videocompress":
            let preset = quality == "Baja" ? AVAssetExportPreset960x540 : AVAssetExportPreset1280x720
            return [try await Converter.compressVideo(first, preset: preset)]
        case "whatsapp":
            let ext = first.pathExtension.lowercased()
            if ["mp4", "mov", "m4v"].contains(ext) {
                return [try await Converter.compressVideoWhatsApp(first)]
            }
            return [try Converter.compressPhoto(first, maxSide: 1600, quality: 0.8, suffix: "-whatsapp")]
        case "audio":
            return [try await Converter.audioToM4A(first)]
        case "video2audio":
            return [try await Converter.videoToAudio(first)]
        case "video2gif":
            return [try await Converter.gifFromVideo(first)]
        case "gifphotos":
            return [try Converter.gifFromPhotos(input, secondsPerPhoto: secondsPerPhoto)]
        case "trim":
            let ext = first.pathExtension.lowercased()
            let isVideo = ["mp4", "mov", "m4v"].contains(ext)
            return [try await Converter.trim(first, start: Double(trimStart) ?? 0,
                                             end: Double(trimEnd) ?? 0, isVideo: isVideo)]
        default:
            return []
        }
    }
}

// MARK: - Escáner de documentos (VisionKit)

struct DocumentScanner: UIViewControllerRepresentable {
    var onFinish: (URL?) -> Void

    func makeUIViewController(context: Context) -> VNDocumentCameraViewController {
        let vc = VNDocumentCameraViewController()
        vc.delegate = context.coordinator
        return vc
    }
    func updateUIViewController(_ vc: VNDocumentCameraViewController, context: Context) {}
    func makeCoordinator() -> Coordinator { Coordinator(onFinish: onFinish) }

    final class Coordinator: NSObject, VNDocumentCameraViewControllerDelegate {
        var onFinish: (URL?) -> Void
        init(onFinish: @escaping (URL?) -> Void) { self.onFinish = onFinish }

        func documentCameraViewController(_ controller: VNDocumentCameraViewController,
                                          didFinishWith scan: VNDocumentCameraScan) {
            controller.dismiss(animated: true)
            var images: [URL] = []
            for i in 0..<scan.pageCount {
                let img = scan.imageOfPage(at: i)
                let tmp = FileManager.default.temporaryDirectory
                    .appendingPathComponent("escaneo-\(i).jpg")
                if let data = img.jpegData(compressionQuality: 0.85) {
                    try? data.write(to: tmp)
                    images.append(tmp)
                }
            }
            let pdf = try? Converter.imagesToPDF(images, name: "escaneado")
            onFinish(pdf)
        }
        func documentCameraViewControllerDidCancel(_ controller: VNDocumentCameraViewController) {
            controller.dismiss(animated: true)
            onFinish(nil)
        }
        func documentCameraViewController(_ controller: VNDocumentCameraViewController,
                                          didFailWithError error: Error) {
            controller.dismiss(animated: true)
            onFinish(nil)
        }
    }
}
