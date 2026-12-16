// Lectores de datos de impresión: MakerWorld (vía WKWebView), .3mf laminado y .gcode.

import Foundation

struct FilamentUse: Equatable {
    var type: String
    var grams: Double
    var color: String? = nil
}

/// Un perfil / placa importable
struct PrintOption: Identifiable, Equatable {
    var id: String
    var title: String
    var seconds: Double
    var grams: Double
    var filaments: [FilamentUse]
    var printer: String? = nil // nombre de impresora tal como viene (A1, P1S…)
}

struct ImportResult: Equatable {
    enum Source { case makerworld, threeMF, gcode }
    var source: Source
    var name: String // título del modelo o nombre de archivo
    var options: [PrintOption]
}

struct ImportError: LocalizedError {
    let message: String
    init(_ m: String) { message = m }
    var errorDescription: String? { message }
}

// MARK: - Utilidades de expresiones regulares

private func regex(_ pattern: String, _ opts: NSRegularExpression.Options = []) -> NSRegularExpression {
    try! NSRegularExpression(pattern: pattern, options: opts)
}

/// Primer grupo capturado (o nil).
func match(_ pattern: String, _ text: String, _ opts: NSRegularExpression.Options = [], group: Int = 1) -> String? {
    let ns = text as NSString
    guard let m = regex(pattern, opts).firstMatch(in: text, range: NSRange(location: 0, length: ns.length)) else { return nil }
    let r = m.range(at: group)
    return r.location == NSNotFound ? nil : ns.substring(with: r)
}

/// Todas las coincidencias, con sus grupos (el 0 es la coincidencia completa).
func matches(_ pattern: String, _ text: String, _ opts: NSRegularExpression.Options = []) -> [[String?]] {
    let ns = text as NSString
    return regex(pattern, opts).matches(in: text, range: NSRange(location: 0, length: ns.length)).map { m in
        (0..<m.numberOfRanges).map { i in
            let r = m.range(at: i)
            return r.location == NSNotFound ? nil : ns.substring(with: r)
        }
    }
}

private func sum(_ a: [Double]) -> Double { a.reduce(0, +) }

/// Como parseFloat de JavaScript: lee el número al inicio del texto.
func parseFloatJS(_ s: String?) -> Double {
    guard let s, let m = match(#"^\s*([+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?)"#, s) else { return .nan }
    return Double(m) ?? .nan
}

private func nums(_ s: String) -> [Double] {
    s.components(separatedBy: CharacterSet(charactersIn: ",;")).map { parseFloatJS($0) }.filter { !$0.isNaN }
}

// MARK: - Utilidades

/// Convierte el tipo de filamento a uno de los materiales de la calculadora.
func toMaterial(_ type: String?) -> Material? {
    let t = (type ?? "").uppercased()
    if t.contains("PETG") || t.contains("PET-G") || t == "PET" { return .PETG }
    if t.contains("TPU") || t.contains("TPE") || t.contains("FLEX") { return .TPU }
    if t.contains("PLA") { return .PLA }
    return nil
}

/// Material principal (el de más gramos).
func mainFilament(_ f: [FilamentUse]) -> FilamentUse? {
    f.enumerated().sorted { a, b in a.element.grams != b.element.grams ? a.element.grams > b.element.grams : a.offset < b.offset }.first?.element
}

/// Busca la impresora de la lista que coincide con el nombre ("A1", "A1 mini", "P1S"…).
func matchPrinter(_ name: String?) -> String? {
    guard let name else { return nil }
    var n = name.lowercased()
    n = regex(#"bambu\s*lab\s*"#).stringByReplacingMatches(in: n, range: NSRange(location: 0, length: (n as NSString).length), withTemplate: "")
    n = regex(#"\s+"#).stringByReplacingMatches(in: n, range: NSRange(location: 0, length: (n as NSString).length), withTemplate: " ")
    n = n.trimmingCharacters(in: .whitespaces)
    return PRINTERS.first { $0.id != "custom" && $0.name.lowercased().replacingOccurrences(of: "bambu lab ", with: "") == n }?.id
}

/// "1d 2h 3m 4s", "2h 3m", "35m 10s", "01:02:03" → segundos
func parseDuration(_ s: String) -> Double {
    let str = s.trimmingCharacters(in: .whitespacesAndNewlines)
    if let hms = matches(#"^(\d+):(\d{1,2}):(\d{1,2})$"#, str).first {
        return Double(hms[1]!)! * 3600 + Double(hms[2]!)! * 60 + Double(hms[3]!)!
    }
    let units: [String: Double] = ["d": 86400, "h": 3600, "m": 60, "s": 1]
    var total = 0.0
    var found = false
    for m in matches(#"(\d+(?:\.\d+)?)\s*([dhms])"#, str, [.caseInsensitive]) {
        found = true
        total += Double(m[1]!)! * units[m[2]!.lowercased()]!
    }
    return found ? jsRound(total) : .nan
}

// MARK: - MakerWorld

/// Acepta enlaces de MakerWorld (con o sin idioma, con #profileId=…)
func makerWorldModelUrl(_ input: String) -> (url: URL, profileId: String?)? {
    let p = #"https?://(?:www\.)?makerworld\.com(?:\.cn)?/(?:[a-z]{2}(?:-[a-z]{2})?/)?models/(\d+)[^\s#]*(?:#profileId-?=?(\d+))?"#
    guard let m = matches(p, input, [.caseInsensitive]).first, let id = m[1] else { return nil }
    return (URL(string: "https://makerworld.com/en/models/\(id)")!, m[2])
}

/// Script que se inyecta en el WKWebView: espera __NEXT_DATA__ y envía los perfiles.
let MAKERWORLD_INJECT = """
(function () {
  var tries = 0;
  function send(o) { window.webkit.messageHandlers.mw.postMessage(JSON.stringify(o)); }
  function attempt() {
    tries++;
    try {
      var el = document.getElementById('__NEXT_DATA__');
      if (el) {
        var d = JSON.parse(el.textContent);
        var des = d && d.props && d.props.pageProps && d.props.pageProps.design;
        if (des && des.instances) {
          send({ ok: true, title: des.title, instances: des.instances.map(function (i) {
            var mi = (i.extention && i.extention.modelInfo) || {};
            return { id: i.id, title: i.title, prediction: i.prediction, weight: i.weight, isDefault: i.isDefault,
              filaments: i.instanceFilaments || [], printer: mi.compatibility && mi.compatibility.devProductName };
          }) });
          return;
        }
      }
    } catch (e) { send({ ok: false, error: String(e) }); return; }
    if (tries < 40) setTimeout(attempt, 500);
    else send({ ok: false, error: 'not_found' });
  }
  attempt();
})();
"""

private func double(_ v: Any?) -> Double {
    if let n = v as? NSNumber { return n.doubleValue }
    if let s = v as? String { return parseFloatJS(s) }
    return .nan
}

private func string(_ v: Any?) -> String? {
    if let s = v as? String { return s }
    if let n = v as? NSNumber { return n.stringValue }
    return nil
}

func parseMakerWorldMessage(_ raw: String) throws -> ImportResult {
    guard let msg = try? JSONSerialization.jsonObject(with: Data(raw.utf8)) as? [String: Any] else {
        throw ImportError("Respuesta inválida de MakerWorld.")
    }
    if (msg["ok"] as? Bool) != true {
        let err = string(msg["error"]) ?? "error"
        throw ImportError(err == "not_found" ? "No encontré perfiles de impresión en esa página." : err)
    }
    let instances = (msg["instances"] as? [[String: Any]]) ?? []
    let valid = instances.filter { double($0["prediction"]) > 0 && double($0["weight"]) > 0 }
    let sorted = valid.enumerated().sorted { a, b in
        let da = (a.element["isDefault"] as? Bool) == true ? 1 : 0
        let db = (b.element["isDefault"] as? Bool) == true ? 1 : 0
        return da != db ? da > db : a.offset < b.offset
    }.map { $0.element }
    let options: [PrintOption] = sorted.map { i in
        let id = string(i["id"]) ?? ""
        let title = (i["title"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? "Perfil \(id)"
        let fil = ((i["filaments"] as? [[String: Any]]) ?? []).map { f in
            FilamentUse(type: string(f["type"]) ?? "", grams: { let g = double(f["usedG"]); return g.isNaN ? 0 : g }(),
                        color: f["color"] as? String)
        }
        return PrintOption(id: id, title: title, seconds: double(i["prediction"]), grams: double(i["weight"]),
                           filaments: fil, printer: i["printer"] as? String)
    }
    if options.isEmpty { throw ImportError("El modelo no tiene perfiles con tiempo y gramos.") }
    let title = (msg["title"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? "Modelo de MakerWorld"
    return ImportResult(source: .makerworld, name: title, options: options)
}

// MARK: - .3mf (Bambu Studio / OrcaSlicer)

private func attr(_ tag: String, _ name: String) -> String? {
    match("\\b\(name)=\"([^\"]*)\"", tag)
}

private func meta(_ block: String, _ key: String) -> String? {
    match("<metadata[^>]*key=\"\(key)\"[^>]*value=\"([^\"]*)\"", block)
}

private func utf8(_ d: Data) -> String { String(decoding: d, as: UTF8.self) }

private func stripExt(_ name: String, _ pattern: String) -> String {
    regex(pattern, [.caseInsensitive]).stringByReplacingMatches(
        in: name, range: NSRange(location: 0, length: (name as NSString).length), withTemplate: "")
}

func parse3mf(_ bytes: Data, fileName: String) throws -> ImportResult {
    let zip: ZipReader
    do { zip = try ZipReader(bytes) } catch { throw ImportError("El archivo no es un .3mf válido.") }

    func file(_ pattern: String) -> ZipReader.Entry? {
        zip.entries.first { match(pattern, $0.name, [.caseInsensitive], group: 0) != nil }
    }
    var printer: String?
    if let e = file(#"^Metadata/project_settings\.config$"#), let d = try? zip.read(e),
       let ps = try? JSONSerialization.jsonObject(with: d) as? [String: Any],
       let model = ps["printer_model"] as? String, !model.isEmpty {
        printer = model
    }

    var options: [PrintOption] = []
    if let e = file(#"^Metadata/slice_info\.config$"#), let d = try? zip.read(e) {
        let xml = utf8(d)
        for m in matches(#"<plate>([\s\S]*?)</plate>"#, xml) {
            let block = m[1] ?? ""
            let seconds = parseFloatJS(meta(block, "prediction"))
            let filaments = matches(#"<filament\b[^>]*/?>"#, block).map { t -> FilamentUse in
                let tag = t[0] ?? ""
                return FilamentUse(type: attr(tag, "type") ?? "", grams: parseFloatJS(attr(tag, "used_g") ?? "0"), color: attr(tag, "color"))
            }
            var grams = parseFloatJS(meta(block, "weight"))
            if !(grams > 0) { grams = sum(filaments.map(\.grams)) }
            guard seconds > 0, grams > 0 else { continue }
            let idx = meta(block, "index") ?? String(options.count + 1)
            options.append(PrintOption(id: "plate-\(idx)", title: "Placa \(idx)", seconds: seconds, grams: grams,
                                       filaments: filaments, printer: printer))
        }
    }
    // Sin slice_info: probar con el G-code embebido (archivos .gcode.3mf)
    if options.isEmpty {
        let gcodes = zip.entries.filter { match(#"^Metadata/plate_\d+\.gcode$"#, $0.name, [.caseInsensitive], group: 0) != nil }
            .sorted { $0.name < $1.name }
        for e in gcodes {
            guard let d = try? zip.read(e), let g = parseGcode(utf8(d)) else { continue }
            let n = match(#"plate_(\d+)"#, e.name, [.caseInsensitive]) ?? ""
            options.append(PrintOption(id: e.name, title: "Placa \(n)", seconds: g.seconds, grams: g.grams,
                                       filaments: g.filaments, printer: g.printer ?? printer))
        }
    }
    if options.isEmpty {
        throw ImportError("Este .3mf no está laminado. Ábrelo en Bambu Studio u OrcaSlicer, pulsa \"Laminar placa\" y guarda el proyecto.")
    }
    if options.count > 1 {
        options.insert(PrintOption(id: "all", title: "Todas las placas (\(options.count))",
                                   seconds: sum(options.map(\.seconds)), grams: sum(options.map(\.grams)),
                                   filaments: options.flatMap(\.filaments), printer: printer), at: 0)
    }
    return ImportResult(source: .threeMF, name: stripExt(fileName, #"\.(gcode\.)?3mf$"#), options: options)
}

// MARK: - .gcode (Bambu Studio, OrcaSlicer, PrusaSlicer, Cura)

struct GcodeData {
    var seconds: Double
    var grams: Double
    var filaments: [FilamentUse]
    var printer: String?
}

/// Lee los comentarios del G-code. Basta con el inicio y el final del archivo.
func parseGcode(_ text: String) -> GcodeData? {
    func get(_ p: String) -> String? { match(p, text, [.caseInsensitive]) }

    // Tiempo
    var seconds = Double.nan
    let timeStr = get(#";\s*total estimated time:\s*([^;\n]+)"#) // Bambu
        ?? get(#";\s*estimated printing time \(normal mode\)\s*=\s*([^\n]+)"#) // Orca / Prusa
        ?? get(#";\s*estimated printing time\s*=\s*([^\n]+)"#)
    if let timeStr { seconds = parseDuration(timeStr) }
    if seconds.isNaN, let cura = match(#";TIME:(\d+)"#, text) { seconds = Double(cura) ?? .nan } // Cura

    // Gramos
    var grams = Double.nan
    let total = get(#";\s*total filament weight \[g\]\s*[:=]\s*([\d.]+)"#) ?? get(#";\s*total filament used \[g\]\s*[:=]\s*([\d.]+)"#)
    let perFilament = get(#";\s*filament used \[g\]\s*[:=]\s*([^\n]+)"#)
    let perList = perFilament.map(nums) ?? []
    if let total { grams = parseFloatJS(total) } else if !perList.isEmpty { grams = sum(perList) }
    if grams.isNaN, let m = get(#";Filament used:\s*([\d.]+)m"#) {
        // Cura: ;Filament used: 1.23456m → gramos aprox. con PLA 1,75 mm (1 m ≈ 2,98 g)
        grams = jsRound(parseFloatJS(m) * 2.98 * 10) / 10
    }
    guard seconds > 0, grams > 0 else { return nil }

    let typeLine = get(#";\s*filament_type\s*=\s*([^\n]+)"#) ?? get(#";\s*filament_type:\s*([^\n]+)"#) ?? ""
    let types = typeLine.components(separatedBy: CharacterSet(charactersIn: ";,"))
        .map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
    let filaments: [FilamentUse] = perList.isEmpty
        ? [FilamentUse(type: types.first ?? "", grams: grams)]
        : perList.enumerated().map { i, g in FilamentUse(type: i < types.count ? types[i] : (types.first ?? ""), grams: g) }
    let printer = get(#";\s*printer_model\s*=\s*([^\n]+)"#)?.trimmingCharacters(in: .whitespaces)
    return GcodeData(seconds: seconds, grams: jsRound(grams * 100) / 100,
                     filaments: filaments.filter { $0.grams > 0 }, printer: printer)
}

func gcodeResult(_ text: String, fileName: String) throws -> ImportResult {
    guard let g = parseGcode(text) else {
        throw ImportError("No encontré el tiempo ni los gramos en ese G-code. ¿Viene de Bambu Studio, OrcaSlicer, PrusaSlicer o Cura?")
    }
    return ImportResult(source: .gcode, name: stripExt(fileName, #"\.(bgcode|gcode|gco|g)$"#),
                        options: [PrintOption(id: "gcode", title: "G-code", seconds: g.seconds, grams: g.grams,
                                              filaments: g.filaments, printer: g.printer)])
}

// MARK: - Archivos locales

private let CHUNK = 512 * 1024 // los datos del G-code están al inicio (Bambu) o al final (Orca/Prusa/Cura)

/// Lee un .3mf / .gcode desde una URL de archivo local.
func importFile(at url: URL, displayName: String? = nil) throws -> ImportResult {
    let name = displayName ?? url.lastPathComponent
    let lower = name.lowercased()
    if lower.hasSuffix(".3mf") {
        return try parse3mf(try Data(contentsOf: url), fileName: name)
    }
    if lower.hasSuffix(".bgcode") {
        throw ImportError("El G-code binario (.bgcode) no se puede leer. En PrusaSlicer desactiva \"G-code binario\" o exporta el .3mf.")
    }
    if match(#"\.(gcode|gco|g)$"#, lower, group: 0) == nil {
        throw ImportError("Elige un archivo .3mf o .gcode laminado.")
    }
    // G-code: leer solo el inicio y el final
    let h = try FileHandle(forReadingFrom: url)
    defer { try? h.close() }
    let size = Int(try h.seekToEnd())
    try h.seek(toOffset: 0)
    if size <= CHUNK * 2 {
        return try gcodeResult(utf8(h.readDataToEndOfFile()), fileName: name)
    }
    let head = utf8(try h.read(upToCount: CHUNK) ?? Data())
    try h.seek(toOffset: UInt64(size - CHUNK))
    let tail = utf8(try h.read(upToCount: CHUNK) ?? Data())
    return try gcodeResult(head + "\n" + tail, fileName: name)
}
