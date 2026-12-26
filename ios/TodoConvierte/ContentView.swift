import SwiftUI
import UniformTypeIdentifiers
import VisionKit
import PDFKit

// MARK: - Tema (igual al diseño aprobado Android)

struct Palette {
    let bg: Color, surface: Color, ink: Color, accent: Color, border: Color, muted: Color
    static func of(dark: Bool) -> Palette {
        if dark {
            return Palette(bg: Color(hex: 0x0E1526), surface: Color(hex: 0x182238),
                           ink: .white, accent: Color(hex: 0x38BDF8),
                           border: Color(hex: 0x2A3A5F), muted: Color(hex: 0x9FB0CC))
        }
        return Palette(bg: .white, surface: Color(hex: 0xF2F5FA),
                       ink: Color(hex: 0x16233F), accent: Color(hex: 0x3556D4),
                       border: Color(hex: 0xE2E8F2), muted: Color(hex: 0x5B6B8C))
    }
}

extension Color {
    init(hex: UInt) {
        self.init(red: Double((hex >> 16) & 0xFF) / 255,
                  green: Double((hex >> 8) & 0xFF) / 255,
                  blue: Double(hex & 0xFF) / 255)
    }
}

// MARK: - Herramientas

struct Tool: Identifiable, Hashable {
    let id: String
    let title: String
    let subtitle: String
    let icon: String
    let category: String
    let types: [UTType]
    let multiple: Bool

    static let all: [Tool] = [
        Tool(id: "image", title: "Convertir imagen", subtitle: "JPG, PNG, HEIC y WebP entre sí", icon: "photo", category: "Imágenes", types: [.image], multiple: false),
        Tool(id: "batch", title: "Convertir por lotes", subtitle: "Varias fotos al mismo formato", icon: "photo.stack", category: "Imágenes", types: [.image], multiple: true),
        Tool(id: "crop", title: "Recortar y girar foto", subtitle: "Proporciones y giro", icon: "crop.rotate", category: "Imágenes", types: [.image], multiple: false),
        Tool(id: "bgremove", title: "Quitar fondo de foto", subtitle: "PNG con transparencia, en el teléfono", icon: "wand.and.stars", category: "Imágenes", types: [.image], multiple: false),
        Tool(id: "ocr", title: "Foto a texto (OCR)", subtitle: "Lee el texto sin internet", icon: "text.viewfinder", category: "Imágenes", types: [.image], multiple: false),
        Tool(id: "img2pdf", title: "Imagen a PDF", subtitle: "Una o varias fotos en un PDF", icon: "doc.richtext", category: "PDF", types: [.image], multiple: true),
        Tool(id: "pdf2img", title: "PDF a imagen", subtitle: "Cada página como foto", icon: "doc.on.doc", category: "PDF", types: [.pdf], multiple: false),
        Tool(id: "merge", title: "Unir PDF", subtitle: "Varios PDF en uno solo", icon: "doc.on.doc.fill", category: "PDF", types: [.pdf], multiple: true),
        Tool(id: "split", title: "Dividir PDF", subtitle: "Un PDF por cada página", icon: "scissors", category: "PDF", types: [.pdf], multiple: false),
        Tool(id: "pdfcompress", title: "Comprimir PDF", subtitle: "Mismo PDF, menos peso", icon: "arrow.down.doc", category: "PDF", types: [.pdf], multiple: false),
        Tool(id: "scan", title: "Escanear documento a PDF", subtitle: "Con la cámara, sin internet", icon: "doc.viewfinder", category: "PDF", types: [], multiple: false),
        Tool(id: "sign", title: "Firmar PDF", subtitle: "Dibuja tu firma y estampala", icon: "signature", category: "PDF", types: [.pdf], multiple: false),
        Tool(id: "photocompress", title: "Comprimir foto", subtitle: "Menos peso, buena calidad", icon: "photo.badge.arrow.down", category: "Comprimir", types: [.image], multiple: false),
        Tool(id: "videocompress", title: "Comprimir video", subtitle: "720p o 540p, listo para enviar", icon: "film", category: "Comprimir", types: [.movie, .video], multiple: false),
        Tool(id: "whatsapp", title: "Comprimir para WhatsApp", subtitle: "Foto o video listo para enviar", icon: "message", category: "Comprimir", types: [.image, .movie, .video], multiple: false),
        Tool(id: "audio", title: "Audio a M4A", subtitle: "Convierte cualquier audio", icon: "music.note", category: "Audio y video", types: [.audio], multiple: false),
        Tool(id: "video2audio", title: "Video a audio", subtitle: "Saca el audio en M4A", icon: "waveform", category: "Audio y video", types: [.movie, .video], multiple: false),
        Tool(id: "video2gif", title: "Video a GIF", subtitle: "Hasta 30 segundos", icon: "photo.on.rectangle.angled", category: "Audio y video", types: [.movie, .video], multiple: false),
        Tool(id: "gifphotos", title: "GIF desde fotos", subtitle: "Varias fotos en un GIF", icon: "rectangle.stack.badge.play", category: "Audio y video", types: [.image], multiple: true),
        Tool(id: "trim", title: "Recortar audio o video", subtitle: "Elige inicio y fin en segundos", icon: "timeline.selection", category: "Audio y video", types: [.audio, .movie, .video], multiple: false),
    ]
}

// MARK: - Historial

struct HistoryItem: Identifiable, Codable {
    var id = UUID()
    var title: String
    var detail: String
    var date: Date
}

final class HistoryStore: ObservableObject {
    @Published var items: [HistoryItem] = []
    private let key = "historial"
    init() {
        if let data = UserDefaults.standard.data(forKey: key),
           let decoded = try? JSONDecoder().decode([HistoryItem].self, from: data) {
            items = decoded
        }
    }
    func add(_ title: String, _ detail: String) {
        items.insert(HistoryItem(title: title, detail: detail, date: Date()), at: 0)
        if items.count > 100 { items = Array(items.prefix(100)) }
        if let data = try? JSONEncoder().encode(items) {
            UserDefaults.standard.set(data, forKey: key)
        }
    }
    func clear() {
        items = []
        UserDefaults.standard.removeObject(forKey: key)
    }
}

// MARK: - Estado global (archivos abiertos/compartidos)

final class AppState: ObservableObject {
    static let shared = AppState()
    @Published var incoming: (tool: Tool, urls: [URL])?
    func handle(_ url: URL) {
        let ext = url.pathExtension.lowercased()
        let toolId: String
        switch ext {
        case "pdf": toolId = "pdf2img"
        case "mp4", "mov", "m4v": toolId = "whatsapp"
        case "mp3", "m4a", "wav", "aac", "caf", "aiff": toolId = "audio"
        default: toolId = "image"
        }
        if let tool = Tool.all.first(where: { $0.id == toolId }) {
            incoming = (tool, [url])
        }
    }
}

// MARK: - Vista principal

struct ContentView: View {
    @AppStorage("temaOscuro") private var dark = false
    @StateObject private var history = HistoryStore()
    @ObservedObject private var appState = AppState.shared
    @State private var tab = 0
    @State private var openTool: Tool?
    @State private var incomingURLs: [URL] = []

    var palette: Palette { Palette.of(dark: dark) }

    var body: some View {
        TabView(selection: $tab) {
            home.tabItem { Label("Inicio", systemImage: "house") }.tag(0)
            toolsList.tabItem { Label("Herramientas", systemImage: "wrench.and.screwdriver") }.tag(1)
            historyView.tabItem { Label("Historial", systemImage: "clock") }.tag(2)
            settings.tabItem { Label("Ajustes", systemImage: "gearshape") }.tag(3)
        }
        .tint(palette.accent)
        .preferredColorScheme(dark ? .dark : .light)
        .sheet(item: $openTool) { tool in
            ToolView(tool: tool, palette: palette, history: history, presetURLs: incomingURLs)
                .onDisappear { incomingURLs = [] }
        }
        .onChange(of: appState.incoming?.tool.id) { _, _ in
            if let inc = appState.incoming {
                incomingURLs = inc.urls
                openTool = inc.tool
                appState.incoming = nil
            }
        }
    }

    private var header: some View {
        HStack(spacing: 10) {
            Image("Logo").resizable().scaledToFit().frame(width: 40, height: 40)
                .clipShape(RoundedRectangle(cornerRadius: 8))
            Text("TodoConvierte").font(.title2.bold()).foregroundColor(palette.ink)
            Spacer()
        }
    }

    private var home: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                header
                HStack(spacing: 8) {
                    Image(systemName: "wifi.slash").foregroundColor(palette.accent)
                    Text("Conversiones 100% offline · tus archivos no salen del teléfono")
                        .font(.subheadline).foregroundColor(palette.muted)
                }
                Button {
                    openTool = Tool.all[0]
                } label: {
                    VStack(spacing: 8) {
                        Image(systemName: "doc.badge.plus").font(.largeTitle).foregroundColor(palette.accent)
                        Text("Toca para elegir un archivo").font(.headline).foregroundColor(palette.ink)
                        Text("Foto, PDF, audio o video").font(.subheadline).foregroundColor(palette.muted)
                    }
                    .frame(maxWidth: .infinity).padding(.vertical, 28)
                    .background(palette.surface)
                    .overlay(RoundedRectangle(cornerRadius: 8)
                        .strokeBorder(palette.accent, style: StrokeStyle(lineWidth: 1.5, dash: [6, 4])))
                    .cornerRadius(8)
                }
                Text("Herramientas rápidas").font(.headline).foregroundColor(palette.ink)
                ForEach(Tool.all) { tool in toolRow(tool) }
            }
            .padding()
        }
        .background(palette.bg)
    }

    private var toolsList: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                header
                ForEach(["Imágenes", "PDF", "Comprimir", "Audio y video"], id: \.self) { cat in
                    Text(cat).font(.headline).foregroundColor(palette.ink)
                    ForEach(Tool.all.filter { $0.category == cat }) { tool in toolRow(tool) }
                }
            }
            .padding()
        }
        .background(palette.bg)
    }

    private func toolRow(_ tool: Tool) -> some View {
        Button { openTool = tool } label: {
            HStack(spacing: 12) {
                Image(systemName: tool.icon)
                    .frame(width: 40, height: 40)
                    .background(palette.surface).foregroundColor(palette.accent)
                    .cornerRadius(8)
                VStack(alignment: .leading, spacing: 2) {
                    Text(tool.title).font(.body.weight(.semibold)).foregroundColor(palette.ink)
                    Text(tool.subtitle).font(.caption).foregroundColor(palette.muted)
                }
                Spacer()
                Image(systemName: "chevron.right").foregroundColor(palette.muted)
            }
            .padding(10)
            .overlay(RoundedRectangle(cornerRadius: 8).stroke(palette.border))
            .cornerRadius(8)
        }
    }

    private var historyView: some View {
        VStack(alignment: .leading, spacing: 16) {
            header
            if history.items.isEmpty {
                Spacer()
                VStack(spacing: 8) {
                    Image(systemName: "clock").font(.largeTitle).foregroundColor(palette.muted)
                    Text("Todavía no convertiste nada").foregroundColor(palette.muted)
                }.frame(maxWidth: .infinity)
                Spacer()
            } else {
                List {
                    ForEach(history.items) { item in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(item.title).font(.body.weight(.semibold))
                            Text(item.detail).font(.caption).foregroundColor(palette.muted)
                            Text(item.date, style: .date).font(.caption2).foregroundColor(palette.muted)
                        }
                    }
                }
                .listStyle(.plain)
                Button("Limpiar historial", role: .destructive) { history.clear() }
            }
        }
        .padding()
        .background(palette.bg)
    }

    private var settings: some View {
        VStack(alignment: .leading, spacing: 16) {
            header
            Toggle("Tema oscuro", isOn: $dark)
                .padding()
                .background(palette.surface).cornerRadius(8)
            VStack(alignment: .leading, spacing: 6) {
                Text("Acerca de").font(.headline).foregroundColor(palette.ink)
                Text("TodoConvierte 1.2.0 para iPhone. Convierte archivos sin subirlos a internet.")
                    .font(.subheadline).foregroundColor(palette.muted)
                Link("Ver novedades en GitHub",
                     destination: URL(string: "https://github.com/bsolutionrd/TodoConvierte/releases")!)
                    .foregroundColor(palette.accent)
            }
            .padding().frame(maxWidth: .infinity, alignment: .leading)
            .background(palette.surface).cornerRadius(8)
            Spacer()
        }
        .padding()
        .background(palette.bg)
    }
}
