// Pruebas de los lectores y del cálculo (corren en la Mac, sin simulador).
// Uso: nativo/ios/Tests/run.sh

import Foundation

var failures = 0
func check(_ cond: Bool, _ what: String) {
    print((cond ? "ok   " : "FALLA") + "  " + what)
    if !cond { failures += 1 }
}

// --- G-code ---
let bambu = "; HEADER_BLOCK_START\n; BambuStudio 02.03.01\n; model printing time: 1h 1m 52s; total estimated time: 1h 8m 2s\n; total layer number: 120\n; total filament length [mm] : 4821.33\n; total filament weight [g] : 14.38\n; filament_type = PLA;PETG\n; filament used [g] = 12.00, 2.38\n; printer_model = Bambu Lab A1 mini\n"
let b = parseGcode(bambu)!
check(b.seconds == 4082 && b.grams == 14.38, "Bambu: tiempo y gramos")
check(b.filaments == [FilamentUse(type: "PLA", grams: 12), FilamentUse(type: "PETG", grams: 2.38)], "Bambu: filamentos")
check(b.printer == "Bambu Lab A1 mini", "Bambu: impresora")

let orca = parseGcode("G1 X1\n; filament used [mm] = 3000.12\n; filament used [g] = 8.95\n; total filament used [g] = 8.95\n; estimated printing time (normal mode) = 2h 5m 12s\n; filament_type = PETG\n")!
check(orca.seconds == 7512 && orca.grams == 8.95 && orca.filaments.first?.type == "PETG", "OrcaSlicer")

let prusa = parseGcode("; filament used [g] = 21.37\n; estimated printing time (normal mode) = 1d 2h 3m 4s\n; filament_type = PLA\n")!
check(prusa.seconds == 93784 && prusa.grams == 21.37, "PrusaSlicer")

let cura = parseGcode(";FLAVOR:Marlin\n;TIME:5432\n;Filament used: 3.5m\n")!
check(cura.seconds == 5432 && cura.grams == 10.4, "Cura")
check(parseGcode("nada") == nil, "G-code sin datos")

// --- .3mf ---
let args = CommandLine.arguments
if args.count >= 3 {
    let sliced = try! parse3mf(Data(contentsOf: URL(fileURLWithPath: args[1])), fileName: "Soporte.3mf")
    check(sliced.name == "Soporte" && sliced.options.count == 3, "3mf: nombre y 3 opciones")
    check(sliced.options[0].id == "all" && sliced.options[0].seconds == 5461 && abs(sliced.options[0].grams - 29.6) < 0.001, "3mf: total de placas")
    check(sliced.options[1].title == "Placa 1" && sliced.options[1].printer == "Bambu Lab A1", "3mf: placa 1 e impresora")
    check(sliced.options[2].filaments.first?.type == "TPU", "3mf: placa 2 TPU")
    do {
        _ = try parse3mf(Data(contentsOf: URL(fileURLWithPath: args[2])), fileName: "a.3mf")
        check(false, "3mf sin laminar debe fallar")
    } catch { check(error.localizedDescription.contains("no está laminado"), "3mf sin laminar: mensaje") }
}

// --- MakerWorld ---
let mw = makerWorldModelUrl("mira https://makerworld.com/es/models/1451728-ultimate-3d#profileId-2201347 ok")
check(mw?.url.absoluteString == "https://makerworld.com/en/models/1451728" && mw?.profileId == "2201347", "Enlace MakerWorld con perfil")
check(makerWorldModelUrl("https://makerworld.com/models/2034465?from=search")?.profileId == nil, "Enlace MakerWorld sin perfil")
check(makerWorldModelUrl("https://example.com") == nil, "Enlace que no es MakerWorld")

let msg = ##"{"ok":true,"title":"T","instances":[{"id":1,"title":"a","prediction":5163,"weight":23,"isDefault":false,"filaments":[{"type":"PLA","usedG":"23","color":"#161616"}],"printer":"X2D"},{"id":2,"title":"b","prediction":3540,"weight":15,"isDefault":true,"filaments":[{"type":"PLA","usedG":"15"}],"printer":"A1"}]}"##
let r = try! parseMakerWorldMessage(msg)
check(r.name == "T" && r.options.map(\.id) == ["2", "1"], "MakerWorld: perfil por defecto primero")

// --- utilidades ---
check(toMaterial("PLA Silk") == .PLA && toMaterial("PETG HF") == .PETG && toMaterial("TPU 95A") == .TPU && toMaterial("ABS") == nil, "toMaterial")
check(matchPrinter("Bambu Lab A1 mini") == "a1mini" && matchPrinter("P1S") == "p1s" && matchPrinter("X1C") == nil, "matchPrinter")
check(parseDuration("35m 10s") == 2110 && parseDuration("01:02:03") == 3723, "parseDuration")

// --- cálculo ---
let s = Settings()
let one = calculate(Piece(name: "", grams: 50, hours: 3.5, qty: 1, material: .PLA), s)!
// máquina 224/h × 3,5 = 784; material 50 × 20 = 1000; costo 1784; × 5 = 8920 < 10000 → mínimo
check(one.kind == .retail && one.unitCost == 1784 && one.total == 10000 && one.minApplied && one.profit == 8216, "Cálculo minorista con mínimo")
let many = calculate(Piece(name: "", grams: 50, hours: 3.5, qty: 12, material: .PLA), s)!
check(many.kind == .wholesale && many.low == 36394 && many.high == 39605, "Cálculo mayorista")
let mix = calculate(Piece(name: "", grams: 20, hours: 1, qty: 1, material: .PLA,
                          mix: [MixPart(material: .PLA, grams: 15), MixPart(material: .TPU, grams: 5)]), s)!
check(mix.materialUnit == 15 * 20 + 5 * 28, "Mezcla de materiales")
check(clp(1234567) == "$1.234.567" && clp(-50) == "-$50" && clp(999) == "$999", "Formato CLP")
check(num(3.5) == "3,5" && num(14.38) == "14,38" && num(2) == "2", "Formato número")
check(parseNum("3,5") == 3.5 && parseNum("1.000") == 1000 && parseNum("2.5") == 2.5 && parseNum("").isNaN, "parseNum")

// --- monedas ---
check(money(1234567, currencyOf("CLP")) == "$1.234.567", "Moneda CLP")
check(money(1234.5, currencyOf("BRL")) == "R$ 1.234,50", "Moneda BRL")
check(money(1234.5, currencyOf("PEN")) == "S/ 1,234.50", "Moneda PEN")
check(money(1234.567, currencyOf("ARS")) == "$1.234,57", "Moneda ARS")
check(money(14999.6, currencyOf("PYG")) == "₲ 15.000", "Moneda PYG")
check(money(-2.675, currencyOf("BRL")) == "-R$ 2,68", "Redondeo de negativos")
check(currencyOf("XXX").code == "CLP", "Moneda desconocida → CLP")
var brl = Settings()
brl.currency = "BRL"; brl.pricePerGram = ["PLA": 0.10, "PETG": 0.12, "TPU": 0.15]
brl.depreciation = 1; brl.electricity = 0.1; brl.nozzleWear = 0.1; brl.minOrder = 0
let rb = calculate(Piece(name: "", grams: 50, hours: 3.5, qty: 3, material: .PLA), brl)!
check(abs(rb.totalCost - 27.6) < 1e-9 && abs(rb.total - 138) < 1e-9 && abs(rb.unitPrice - 46) < 1e-9, "Cálculo con decimales (BRL)")
let wb = calculate(Piece(name: "", grams: 50, hours: 3.5, qty: 11, material: .PLA), brl)!
check(abs(wb.low - 172.04) < 1e-9, "Mayorista con decimales")

// --- presupuesto ---
var pen = Settings()
pen.currency = "PEN"; pen.businessName = "Taller"; pen.taxId = "20123456789"; pen.phone = "+51 999"; pen.validityDays = 0; pen.notes = "50 % de anticipo"
let t = quoteText(Quote(piece: Piece(name: "Soporte", grams: 10, hours: 1, qty: 2, material: .PETG), unitPrice: 12.5, total: 25, client: "Ana", business: pen))
check(t.hasPrefix("Presupuesto — Taller\nRUC: 20123456789\n+51 999\n"), "Texto: encabezado del negocio")
check(t.contains("Cliente: Ana\nPieza: Soporte\nMaterial: PETG\nCantidad: 2\nPrecio por unidad: S/ 12.50\nTotal: S/ 25.00 (PEN)"), "Texto: detalle")
check(!t.contains("Válido") && t.hasSuffix("50 % de anticipo"), "Texto: sin validez y con notas")
pen.validityDays = 1
check(quoteText(Quote(piece: Piece(name: "", grams: 10, hours: 1, qty: 1, material: .PLA), unitPrice: 1, total: 1, client: "", business: pen)).contains("Válido por 1 día"), "Texto: validez")

// --- datos guardados antes de este cambio ---
let old = #"{"pricePerGram":{"PLA":21,"PETG":24,"TPU":28},"printerId":"a1","depreciation":97,"electricity":20,"nozzleWear":20,"multiplier":4,"minOrder":5000,"wholesaleLow":70,"wholesaleHigh":85,"businessName":"Mi taller"}"#
let dec = try! JSONDecoder().decode(Settings.self, from: Data(old.utf8))
check(dec.currency == "CLP" && dec.businessName == "Mi taller" && dec.validityDays == 15 && dec.multiplier == 4, "Configuración antigua se lee bien")

print(failures == 0 ? "\nTodo bien." : "\n\(failures) prueba(s) fallaron.")
exit(failures == 0 ? 0 : 1)
