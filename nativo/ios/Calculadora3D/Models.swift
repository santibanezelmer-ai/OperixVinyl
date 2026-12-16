import Foundation
import SwiftUI

/// Datos importados, listos para la calculadora.
struct ApplyData {
    var name: String
    var grams: Double
    var hours: Double
    var material: Material
    var mix: [MixPart]?
    var printerId: String?
    var notes: [String]
}

func fmtTime(_ sec: Double) -> String {
    let h = Int(sec / 3600)
    let m = Int(jsRound(sec.truncatingRemainder(dividingBy: 3600) / 60))
    return h > 0 ? "\(h) h \(m) min" : "\(m) min"
}

/// Convierte un perfil importado en datos para la calculadora.
func toApply(_ res: ImportResult, _ opt: PrintOption, current: Material) -> ApplyData {
    var notes: [String] = []
    var order: [Material] = []
    var byMat: [Material: Double] = [:]
    var unknown: [String] = []
    for f in opt.filaments {
        if let m = toMaterial(f.type) {
            if byMat[m] == nil { order.append(m) }
            byMat[m, default: 0] += f.grams
        } else if !f.type.isEmpty, !unknown.contains(f.type) {
            unknown.append(f.type)
        }
    }
    let main = toMaterial(mainFilament(opt.filaments)?.type) ?? current
    // gramos de materiales desconocidos → se cobran como el material principal
    let known = byMat.values.reduce(0, +)
    if opt.grams - known > 0.05 {
        if byMat[main] == nil { order.append(main) }
        byMat[main, default: 0] += opt.grams - known
    }
    let mix = order.map { MixPart(material: $0, grams: jsRound(byMat[$0]! * 100) / 100) }
    if !unknown.isEmpty {
        notes.append("\(unknown.joined(separator: ", ")) no está en la lista: se calculó con el $/g de \(main.rawValue).")
    }
    if mix.count > 1 {
        notes.append("Mezcla de materiales: \(mix.map { "\($0.material.rawValue) \(num($0.grams)) g" }.joined(separator: " + ")).")
    }
    let printerId = matchPrinter(opt.printer)
    if let p = opt.printer, printerId == nil {
        notes.append("Perfil hecho para \(p): el tiempo puede variar en tu impresora.")
    }
    return ApplyData(
        name: res.name + (res.options.count > 1 ? " — \(opt.title)" : ""),
        grams: jsRound(opt.grams * 100) / 100,
        hours: jsRound(opt.seconds / 3600 * 100) / 100,
        material: main,
        mix: mix.count > 1 ? mix : nil,
        printerId: printerId,
        notes: notes)
}

// MARK: - Calculadora

@MainActor
final class CalculatorModel: ObservableObject {
    private static let storageKey = "calc3d.settings.v1"

    // Pieza (no se guarda)
    @Published var name = ""
    @Published var grams = ""
    @Published var hours = ""
    @Published var qty = "1"
    @Published var material: Material = .PLA
    @Published var mix: [MixPart]? = nil
    @Published var finalPrice = ""
    @Published var client = ""

    // Configuración del taller (se guarda en el teléfono)
    @Published var s: Settings {
        didSet { save() }
    }

    init() {
        if let data = UserDefaults.standard.data(forKey: Self.storageKey),
           let saved = try? JSONDecoder().decode(Settings.self, from: data) {
            s = saved
        } else {
            s = Settings()
        }
    }

    private func save() {
        if let data = try? JSONEncoder().encode(s) {
            UserDefaults.standard.set(data, forKey: Self.storageKey)
        }
    }

    var piece: Piece {
        let q = parseNum(qty)
        return Piece(name: name.trimmingCharacters(in: .whitespaces), grams: parseNum(grams), hours: parseNum(hours),
                     qty: q.isFinite ? max(1, Int(q.rounded(.down))) : 1, material: material, mix: mix)
    }

    var result: CalcResult? { calculate(piece, s) }

    /// Lo que verá el cliente (total y precio por unidad).
    var quote: (total: Double, unitPrice: Double)? {
        guard let r = result else { return nil }
        if r.kind == .retail { return (r.total, r.unitPrice) }
        let d = s.cur.decimals
        let total = roundMoney(parseNum(finalPrice), d)
        guard total > 0 else { return nil }
        return (total, roundMoney(total / Double(piece.qty), d))
    }

    func selectPrinter(_ id: String) {
        guard let p = PRINTERS.first(where: { $0.id == id }) else { return }
        // La depreciación precargada está en pesos chilenos: en otra moneda solo se marca la impresora
        var next = s
        next.printerId = p.id
        if next.printerPresets { next.depreciation = p.depreciation }
        s = next
    }

    func selectMaterial(_ m: Material) {
        material = m
        mix = nil
    }

    func apply(_ d: ApplyData) {
        name = d.name
        grams = num(d.grams)
        hours = num(d.hours)
        material = d.material
        mix = d.mix
        if let id = d.printerId { selectPrinter(id) }
    }

    /// Vuelve costos y márgenes a los valores por defecto; conserva moneda y datos del negocio.
    func resetCosts() {
        var fresh = Settings()
        fresh.currency = s.currency
        fresh.businessName = s.businessName
        fresh.logo = s.logo
        fresh.taxId = s.taxId
        fresh.phone = s.phone
        fresh.email = s.email
        fresh.address = s.address
        fresh.validityDays = s.validityDays
        fresh.notes = s.notes
        s = fresh
    }

    func makeQuote() -> Quote? {
        guard let q = quote else { return nil }
        return Quote(piece: piece, unitPrice: q.unitPrice, total: q.total, client: client, business: s)
    }
}

// MARK: - Importar

@MainActor
final class ImportModel: ObservableObject {
    @Published var link = ""
    @Published var loadingURL: URL? = nil
    @Published var busy = false
    @Published var error: String? = nil
    @Published var result: ImportResult? = nil
    @Published var selected: String? = nil
    @Published var notes: [String] = []

    /// Recibe los datos a aplicar en la calculadora (lo conecta la vista).
    var onApply: ((ApplyData) -> Void)?
    var currentMaterial: () -> Material = { .PLA }
    private var wantedProfile: String?
    private var timeout: Task<Void, Never>?

    func apply(_ res: ImportResult, _ opt: PrintOption) {
        selected = opt.id
        let d = toApply(res, opt, current: currentMaterial())
        notes = d.notes
        onApply?(d)
    }

    private func show(_ res: ImportResult, preferId: String? = nil) {
        result = res
        error = nil
        let opt = res.options.first { $0.id == preferId } ?? res.options[0]
        apply(res, opt)
    }

    func fail(_ e: Error) {
        timeout?.cancel()
        error = e.localizedDescription
        busy = false
        loadingURL = nil
    }

    func readLink(_ text: String) {
        guard let mw = makerWorldModelUrl(text) else {
            error = "Pega un enlace de un modelo de MakerWorld (makerworld.com/…/models/…). Para otros sitios, lamina el modelo e importa el .3mf o .gcode."
            return
        }
        error = nil
        result = nil
        busy = true
        wantedProfile = mw.profileId
        loadingURL = mw.url
        timeout?.cancel()
        timeout = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 30_000_000_000)
            guard !Task.isCancelled else { return }
            self?.fail(ImportError("MakerWorld no respondió. Revisa tu conexión e inténtalo de nuevo."))
        }
    }

    func onMakerWorldMessage(_ data: String) {
        timeout?.cancel()
        loadingURL = nil
        busy = false
        do { show(try parseMakerWorldMessage(data), preferId: wantedProfile) } catch { fail(error) }
    }

    /// Archivo elegido en el selector o abierto desde otra app.
    func importFile(_ url: URL) {
        error = nil
        busy = true
        Task.detached(priority: .userInitiated) {
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            do {
                let res = try Calculadora3D.importFile(at: url)
                await MainActor.run {
                    self.busy = false
                    self.show(res)
                }
            } catch {
                await MainActor.run { self.fail(error) }
            }
        }
    }

    /// Enlaces que llegan con "Compartir → Calculadora 3D" o al abrir un archivo con la app.
    func handleIncoming(_ url: URL) {
        if url.isFileURL {
            importFile(url)
        } else if url.scheme == "cl.calculadora3d.app",
                  let text = URLComponents(url: url, resolvingAgainstBaseURL: false)?
                    .queryItems?.first(where: { $0.name == "text" })?.value {
            if makerWorldModelUrl(text) != nil {
                link = text
                readLink(text)
            } else {
                error = "Lo que compartiste no es un modelo de MakerWorld ni un archivo .3mf/.gcode."
            }
        }
    }
}
