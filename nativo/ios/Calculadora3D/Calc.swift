// Lógica de cálculo, igual a la calculadora web de referencia.
// costo máquina/h = depreciación + electricidad + desgaste de boquilla
// costo unidad   = horas × costo máquina/h + gramos × $/g del material
// 1 a 10 unidades: total = costo total × multiplicador (con precio mínimo por pedido)
// 11+ unidades:    rango = costo total × (1 + margen bajo) … costo total × (1 + margen alto)

import Foundation

enum Material: String, Codable, CaseIterable, Identifiable {
    case PLA, PETG, TPU
    var id: String { rawValue }
}

struct Printer: Identifiable {
    let id: String
    let name: String
    let depreciation: Double
}

let PRINTERS: [Printer] = [
    Printer(id: "a1mini", name: "Bambu Lab A1 Mini", depreciation: 74),
    Printer(id: "a1", name: "Bambu Lab A1", depreciation: 97),
    Printer(id: "p2s", name: "Bambu Lab P2S", depreciation: 139),
    Printer(id: "p1s", name: "Bambu Lab P1S", depreciation: 153),
    Printer(id: "custom", name: "Otra / personalizada", depreciation: 184),
]

let WHOLESALE_FROM = 11

/// Monedas de Sudamérica. Los separadores siguen la costumbre de cada país.
struct Currency: Identifiable, Equatable {
    let code: String
    let country: String
    let symbol: String
    let decimals: Int
    let thousands: String
    let decimal: String
    let plural: String // "pesos chilenos"
    let taxIdLabel: String // RUT, CUIT, RUC…
    var id: String { code }
}

let CURRENCIES: [Currency] = [
    Currency(code: "CLP", country: "Chile", symbol: "$", decimals: 0, thousands: ".", decimal: ",", plural: "pesos chilenos", taxIdLabel: "RUT"),
    Currency(code: "ARS", country: "Argentina", symbol: "$", decimals: 2, thousands: ".", decimal: ",", plural: "pesos argentinos", taxIdLabel: "CUIT"),
    Currency(code: "BOB", country: "Bolivia", symbol: "Bs", decimals: 2, thousands: ".", decimal: ",", plural: "bolivianos", taxIdLabel: "NIT"),
    Currency(code: "BRL", country: "Brasil", symbol: "R$", decimals: 2, thousands: ".", decimal: ",", plural: "reales", taxIdLabel: "CNPJ / CPF"),
    Currency(code: "COP", country: "Colombia", symbol: "$", decimals: 0, thousands: ".", decimal: ",", plural: "pesos colombianos", taxIdLabel: "NIT"),
    Currency(code: "USD", country: "Ecuador", symbol: "$", decimals: 2, thousands: ".", decimal: ",", plural: "dólares estadounidenses", taxIdLabel: "RUC"),
    Currency(code: "PYG", country: "Paraguay", symbol: "₲", decimals: 0, thousands: ".", decimal: ",", plural: "guaraníes", taxIdLabel: "RUC"),
    Currency(code: "PEN", country: "Perú", symbol: "S/", decimals: 2, thousands: ",", decimal: ".", plural: "soles", taxIdLabel: "RUC"),
    Currency(code: "UYU", country: "Uruguay", symbol: "$U", decimals: 2, thousands: ".", decimal: ",", plural: "pesos uruguayos", taxIdLabel: "RUT"),
    Currency(code: "VES", country: "Venezuela", symbol: "Bs.", decimals: 2, thousands: ".", decimal: ",", plural: "bolívares", taxIdLabel: "RIF"),
]

func currencyOf(_ code: String) -> Currency { CURRENCIES.first { $0.code == code } ?? CURRENCIES[0] }

struct Settings: Codable, Equatable {
    var pricePerGram: [String: Double] = ["PLA": 20, "PETG": 24, "TPU": 28]
    var printerId: String = "custom"
    var depreciation: Double = 184
    var electricity: Double = 20
    var nozzleWear: Double = 20
    var multiplier: Double = 5
    var minOrder: Double = 10000
    var wholesaleLow: Double = 70 // %
    var wholesaleHigh: Double = 85 // %
    // Tu negocio: aparece en el presupuesto
    var currency: String = "CLP"
    var businessName: String = ""
    var logo: Data? = nil
    var taxId: String = ""
    var phone: String = ""
    var email: String = ""
    var address: String = ""
    var validityDays: Int = 15 // 0 = sin validez
    var notes: String = ""

    func price(_ m: Material) -> Double { pricePerGram[m.rawValue] ?? 0 }
    var cur: Currency { currencyOf(currency) }
    /// Los valores precargados de las impresoras están en pesos chilenos.
    var printerPresets: Bool { currency == "CLP" }

    // Acepta datos guardados de versiones anteriores a las que les falte algún campo.
    init() {}
    init(from decoder: Decoder) throws {
        let d = Settings()
        let c = try decoder.container(keyedBy: CodingKeys.self)
        pricePerGram = (try? c.decode([String: Double].self, forKey: .pricePerGram)) ?? d.pricePerGram
        printerId = (try? c.decode(String.self, forKey: .printerId)) ?? d.printerId
        depreciation = (try? c.decode(Double.self, forKey: .depreciation)) ?? d.depreciation
        electricity = (try? c.decode(Double.self, forKey: .electricity)) ?? d.electricity
        nozzleWear = (try? c.decode(Double.self, forKey: .nozzleWear)) ?? d.nozzleWear
        multiplier = (try? c.decode(Double.self, forKey: .multiplier)) ?? d.multiplier
        minOrder = (try? c.decode(Double.self, forKey: .minOrder)) ?? d.minOrder
        wholesaleLow = (try? c.decode(Double.self, forKey: .wholesaleLow)) ?? d.wholesaleLow
        wholesaleHigh = (try? c.decode(Double.self, forKey: .wholesaleHigh)) ?? d.wholesaleHigh
        let code = (try? c.decode(String.self, forKey: .currency)) ?? d.currency
        currency = CURRENCIES.contains { $0.code == code } ? code : d.currency
        businessName = (try? c.decode(String.self, forKey: .businessName)) ?? d.businessName
        logo = try? c.decode(Data.self, forKey: .logo)
        taxId = (try? c.decode(String.self, forKey: .taxId)) ?? ""
        phone = (try? c.decode(String.self, forKey: .phone)) ?? ""
        email = (try? c.decode(String.self, forKey: .email)) ?? ""
        address = (try? c.decode(String.self, forKey: .address)) ?? ""
        validityDays = (try? c.decode(Int.self, forKey: .validityDays)) ?? d.validityDays
        notes = (try? c.decode(String.self, forKey: .notes)) ?? ""
    }
}

struct MixPart: Equatable {
    let material: Material
    let grams: Double
}

struct Piece {
    var name: String
    var grams: Double
    var hours: Double
    var qty: Int
    var material: Material
    /// Mezcla de materiales importada (p. ej. PLA + TPU). Se usa solo si suma los mismos gramos que `grams`.
    var mix: [MixPart]? = nil

    /// La mezcla, solo si sigue vigente (el usuario no cambió los gramos).
    var activeMix: [MixPart]? {
        guard let mix, mix.count > 1 else { return nil }
        let total = mix.reduce(0) { $0 + $1.grams }
        return abs(total - grams) < 0.05 ? mix : nil
    }
}

/// Costo del material por unidad, respetando una mezcla importada si sigue vigente.
func materialCost(_ p: Piece, _ s: Settings) -> Double {
    if let mix = p.activeMix {
        return mix.reduce(0) { $0 + $1.grams * s.price($1.material) }
    }
    return p.grams * s.price(p.material)
}

struct CalcResult {
    enum Kind { case retail, wholesale }
    let kind: Kind
    let machineRate: Double
    let machineUnit: Double
    let materialUnit: Double
    let unitCost: Double
    let totalCost: Double
    // retail
    var total: Double = 0
    var unitPrice: Double = 0
    var minApplied = false
    var rawTotal: Double = 0
    var profit: Double = 0
    // wholesale
    var low: Double = 0
    var high: Double = 0
    var unitLow: Double = 0
    var unitHigh: Double = 0
}

/// Redondeo igual a Math.round de JavaScript (0,5 hacia arriba).
func jsRound(_ x: Double) -> Double { (x + 0.5).rounded(.down) }

/// Redondea un monto a los decimales de la moneda (la mitad se aleja del cero: 2,675 → 2,68).
func roundMoney(_ x: Double, _ decimals: Int) -> Double {
    let f = pow(10.0, Double(decimals))
    let r = jsRound(abs(x) * f + 1e-9) / f
    return x < 0 ? -r : r
}

func calculate(_ p: Piece, _ s: Settings) -> CalcResult? {
    guard p.grams > 0, p.hours > 0 else { return nil }
    let qty = max(1, p.qty)
    let rm = { (x: Double) in roundMoney(x, s.cur.decimals) }
    let machineRate = s.depreciation + s.electricity + s.nozzleWear
    let machineUnit = p.hours * machineRate
    let materialUnit = materialCost(p, s)
    let unitCost = machineUnit + materialUnit
    let totalCost = unitCost * Double(qty)

    if qty >= WHOLESALE_FROM {
        let lo = 1 + s.wholesaleLow / 100
        let hi = 1 + s.wholesaleHigh / 100
        var r = CalcResult(kind: .wholesale, machineRate: machineRate, machineUnit: machineUnit,
                           materialUnit: materialUnit, unitCost: unitCost, totalCost: totalCost)
        r.low = rm(totalCost * lo)
        r.high = rm(totalCost * hi)
        r.unitLow = rm(unitCost * lo)
        r.unitHigh = rm(unitCost * hi)
        return r
    }

    let rawTotal = rm(totalCost * s.multiplier)
    let minApplied = s.minOrder > 0 && rawTotal < s.minOrder
    let total = minApplied ? s.minOrder : rawTotal
    var r = CalcResult(kind: .retail, machineRate: machineRate, machineUnit: machineUnit,
                       materialUnit: materialUnit, unitCost: unitCost, totalCost: totalCost)
    r.rawTotal = rawTotal
    r.minApplied = minApplied
    r.total = total
    r.unitPrice = rm(total / Double(qty))
    r.profit = rm(total - rm(totalCost))
    return r
}

/// Monto con el formato de la moneda: $1.234.567 · R$ 1.234,50 · S/ 1,234.50
func money(_ n: Double, _ c: Currency) -> String {
    let r = roundMoney(n, c.decimals)
    let f = Int64(pow(10.0, Double(c.decimals)))
    let cents = Int64((abs(r) * Double(f)).rounded())
    var digits = String(cents / f)
    var whole = ""
    while digits.count > 3 {
        whole = c.thousands + digits.suffix(3) + whole
        digits = String(digits.dropLast(3))
    }
    whole = digits + whole
    var dec = ""
    if c.decimals > 0 {
        let d = String(cents % f)
        dec = c.decimal + String(repeating: "0", count: c.decimals - d.count) + d
    }
    let sep = c.symbol == "$" ? "" : " "
    return (r < 0 ? "-" : "") + c.symbol + sep + whole + dec
}

/// Formato peso chileno: $1.234.567
func clp(_ n: Double) -> String { money(n, CURRENCIES[0]) }

/// Número con coma decimal: 3,5
func num(_ n: Double) -> String {
    guard n.isFinite else { return "" }
    let r = jsRound(n * 100) / 100
    if r == r.rounded() { return String(Int(r)) }
    var s = String(format: "%.2f", r)
    while s.hasSuffix("0") { s.removeLast() }
    return s.replacingOccurrences(of: ".", with: ",")
}

/// Acepta "3,5" o "3.5" (y "1.000" como mil cuando hay 3 decimales tras un punto).
func parseNum(_ text: String) -> Double {
    let t = text.trimmingCharacters(in: .whitespaces)
    if t.isEmpty { return .nan }
    let normalized: String
    if t.range(of: #"^\d{1,3}(\.\d{3})+$"#, options: .regularExpression) != nil {
        normalized = t.replacingOccurrences(of: ".", with: "")
    } else {
        normalized = t.replacingOccurrences(of: ",", with: ".")
    }
    return Double(normalized) ?? .nan
}
