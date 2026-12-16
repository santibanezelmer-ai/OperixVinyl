import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

enum C {
    static let bg = Color(hex: 0xF3F4F6)
    static let card = Color.white
    static let text = Color(hex: 0x111827)
    static let muted = Color(hex: 0x6B7280)
    static let border = Color(hex: 0xE5E7EB)
    static let primary = Color(hex: 0x1D4ED8)
    static let primarySoft = Color(hex: 0xDBEAFE)
    static let green = Color(hex: 0x16A34A)
    static let red = Color(hex: 0xB91C1C)
    static let amber = Color(hex: 0x92400E)
    static let label = Color(hex: 0x374151)
}

extension Color {
    init(hex: UInt32) {
        self.init(red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }
}

struct ContentView: View {
    @StateObject private var m = CalculatorModel()
    @StateObject private var imp = ImportModel()
    @State private var showAdvanced = false
    @State private var confirmReset = false
    @State private var showBusiness = false
    @State private var copied = false
    @State private var pdfURL: URL?
    @State private var alert: String?
    @Environment(\.openURL) private var openURL

    var body: some View {
        let result = m.result
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                header
                ImportCard(model: imp)
                pieceCard
                materialCard
                machineCard
                marginsCard
                businessCard
                ResultCard(m: m, result: result).padding(.top, 4)
                if result != nil { sendCard }
                Spacer(minLength: 40)
            }
            .padding(16)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(C.bg.ignoresSafeArea())
        // Fondo detrás de la barra de estado para que el contenido no se mezcle con la hora
        .safeAreaInset(edge: .top, spacing: 0) { Color.clear.frame(height: 0).background(C.bg) }
        .toolbar {
            ToolbarItemGroup(placement: .keyboard) {
                Spacer()
                Button("Listo") { hideKeyboard() }
            }
        }
        .onAppear {
            let model = m
            imp.onApply = { [weak model] d in model?.apply(d) }
            imp.currentMaterial = { [weak model] in model?.material ?? .PLA }
        }
        .onOpenURL { imp.handleIncoming($0) }
        // En mayorista, el precio final parte en el extremo bajo del rango
        .onChange(of: result?.kind == .wholesale ? result?.low : nil) { _, low in
            if let low { m.finalPrice = num(low) }
        }
        .sheet(item: $pdfURL) { ShareSheet(items: [$0]) }
        .sheet(isPresented: $showBusiness) { BusinessView(m: m) }
        .alert("No se pudo completar", isPresented: Binding(get: { alert != nil }, set: { if !$0 { alert = nil } })) {
            Button("OK", role: .cancel) {}
        } message: { Text(alert ?? "") }
        .confirmationDialog("¿Volver costos y márgenes a los valores por defecto?", isPresented: $confirmReset, titleVisibility: .visible) {
            Button("Restablecer", role: .destructive) { m.resetCosts() }
            Button("Cancelar", role: .cancel) {}
        }
    }

    // MARK: Secciones

    private var header: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Herramienta para makers")
                .font(.system(size: 12, weight: .semibold)).foregroundStyle(C.primary)
                .padding(.horizontal, 10).padding(.vertical, 4)
                .background(C.primarySoft, in: Capsule())
            Text("Calculadora de costos de impresión 3D")
                .font(.system(size: 26, weight: .heavy)).foregroundStyle(C.text).padding(.top, 4)
            Text("Calcula cuánto te cuesta imprimir una pieza y cuánto cobrar. Tus costos y márgenes quedan guardados en este teléfono.")
                .font(.system(size: 14)).foregroundStyle(C.muted)
        }
    }

    private var pieceCard: some View {
        Card(n: 1, title: "La pieza") {
            Field(label: "Nombre de la pieza — opcional") {
                TextField("Ej. Soporte de audífonos", text: $m.name).inputStyle()
            }
            HStack(spacing: 10) {
                NumField(label: "Filamento", text: $m.grams, unit: "g", placeholder: "50")
                NumField(label: "Impresión", text: $m.hours, unit: "h", placeholder: "3,5")
                NumField(label: "Cantidad", text: $m.qty, integer: true)
            }
            Hint("Gramos y horas los entrega tu slicer (Bambu Studio, OrcaSlicer, PrusaSlicer…).")
        }
    }

    private var materialCard: some View {
        Card(n: 2, title: "Material") {
            Picker("Material", selection: Binding(get: { m.material }, set: { m.selectMaterial($0) })) {
                ForEach(Material.allCases) { Text($0.rawValue).tag($0) }
            }
            .pickerStyle(.segmented).padding(.top, 10)
            HStack(spacing: 10) {
                ForEach(Material.allCases) { mat in
                    SettingField(label: "\(mat.rawValue) por gramo", value: Binding(
                        get: { m.s.price(mat) }, set: { m.s.pricePerGram[mat.rawValue] = $0 }), prefix: m.s.cur.symbol)
                }
            }
            Hint("Precio por gramo = precio del rollo ÷ gramos del rollo (un rollo de 1 kg tiene 1.000 g).")
        }
    }

    private var machineCard: some View {
        Card(n: 3, title: "Máquina") {
            Text("Impresora").font(.system(size: 13)).foregroundStyle(C.label).padding(.top, 10)
            FlowLayout(spacing: 8) {
                ForEach(PRINTERS) { p in
                    let on = m.s.printerId == p.id
                    Button { m.selectPrinter(p.id) } label: {
                        Text(p.name + (p.id != "custom" && m.s.printerPresets ? " · \(clp(p.depreciation))/h" : ""))
                            .font(.system(size: 13, weight: on ? .semibold : .regular))
                            .foregroundStyle(on ? C.primary : C.text)
                            .padding(.horizontal, 12).padding(.vertical, 8)
                            .background(on ? C.primarySoft : .clear, in: Capsule())
                            .overlay(Capsule().stroke(on ? C.primary : C.border))
                    }
                    .buttonStyle(.plain)
                }
            }
            Hint(m.s.printerPresets
                 ? "Elegir un modelo precarga su depreciación (precio de compra ÷ 5.000 h de vida útil)."
                 : "Los valores precargados están en pesos chilenos. Calcula la depreciación: precio de compra ÷ 5.000 h de vida útil.")
            HStack(spacing: 10) {
                SettingField(label: "Depreciación", value: $m.s.depreciation, prefix: m.s.cur.symbol, unit: "/h")
            }
            Button { withAnimation { showAdvanced.toggle() } } label: {
                Text("\(showAdvanced ? "▾" : "▸") Configuración avanzada (luz, desgaste de boquilla)")
                    .font(.system(size: 13, weight: .semibold)).foregroundStyle(C.primary)
            }
            .padding(.top, 14)
            if showAdvanced {
                HStack(spacing: 10) {
                    SettingField(label: "Electricidad", value: $m.s.electricity, prefix: m.s.cur.symbol, unit: "/h")
                    SettingField(label: "Desgaste boquilla", value: $m.s.nozzleWear, prefix: m.s.cur.symbol, unit: "/h")
                }
            }
        }
    }

    private var marginsCard: some View {
        Card(n: 4, title: "Márgenes") {
            HStack(spacing: 10) {
                SettingField(label: "Multiplicador (1–10 u.)", value: $m.s.multiplier, unit: "x")
                SettingField(label: "Precio mínimo pedido", value: $m.s.minOrder, prefix: m.s.cur.symbol)
            }
            Hint("Precio = costo × multiplicador (\(num(m.s.multiplier))x = margen de \(num((m.s.multiplier - 1) * 100)) %). Mínimo 0 = sin piso.")
            HStack(spacing: 10) {
                SettingField(label: "Mayorista \(WHOLESALE_FROM)+ bajo", value: $m.s.wholesaleLow, unit: "%")
                SettingField(label: "Mayorista \(WHOLESALE_FROM)+ alto", value: $m.s.wholesaleHigh, unit: "%")
            }
            Button("Restablecer costos y márgenes") { confirmReset = true }
                .font(.system(size: 13, weight: .semibold)).foregroundStyle(C.primary).padding(.top, 14)
        }
    }

    private var businessCard: some View {
        let cur = m.s.cur
        let name = m.s.businessName.trimmed
        return Card(n: 5, title: "Tu negocio y moneda") {
            Text(name.isEmpty ? "Sin nombre todavía" : name)
                .font(.system(size: 15, weight: .semibold)).foregroundStyle(name.isEmpty ? C.muted : C.text).padding(.top, 8)
            Text("\(cur.country) · \(cur.code) (\(cur.plural)) · presupuesto válido " +
                 (m.s.validityDays > 0 ? "\(m.s.validityDays) días" : "sin plazo"))
                .font(.system(size: 12)).foregroundStyle(C.muted)
            Button { showBusiness = true } label: { Text("Configurar negocio y moneda").outlineButton(height: 44, fill: true) }
                .padding(.top, 12)
            Hint("Nombre, logo, \(cur.taxIdLabel), contacto, validez y condiciones: aparecen en el presupuesto.")
        }
    }

    private var sendCard: some View {
        let enabled = m.quote != nil
        return CardBox {
            Text("Enviar presupuesto").font(.system(size: 16, weight: .bold)).foregroundStyle(C.text)
            Field(label: "Cliente — opcional") {
                TextField("Ej. María González", text: $m.client).inputStyle()
            }
            VStack(spacing: 8) {
                HStack(spacing: 8) {
                    Button { exportPdf() } label: { Text("PDF").outlineButton(fill: true) }
                    Button { copyText() } label: { Text(copied ? "¡Copiado!" : "Copiar texto").outlineButton(fill: true) }
                }
                Button { sendWhatsApp() } label: {
                    Text("Enviar por WhatsApp").font(.system(size: 16, weight: .bold)).foregroundStyle(.white)
                        .frame(maxWidth: .infinity, minHeight: 46)
                        .background(C.green, in: RoundedRectangle(cornerRadius: 10))
                }
            }
            .padding(.top, 14)
            .disabled(!enabled).opacity(enabled ? 1 : 0.45)
            Hint("El presupuesto no incluye tus costos ni tu margen.").multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
        }
    }

    // MARK: Acciones

    private func exportPdf() {
        guard let q = m.makeQuote() else { return }
        do { pdfURL = try makeQuotePdf(q) } catch { alert = error.localizedDescription }
    }

    private func sendWhatsApp() {
        guard let q = m.makeQuote() else { return }
        openURL(whatsAppURL(q)) { ok in if !ok { alert = "¿Tienes WhatsApp instalado?" } }
    }

    private func copyText() {
        guard let q = m.makeQuote() else { return }
        hideKeyboard()
        UIPasteboard.general.string = quoteText(q)
        withAnimation { copied = true }
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 1_800_000_000)
            withAnimation { copied = false }
        }
    }
}

extension URL: @retroactive Identifiable {
    public var id: String { absoluteString }
}

func hideKeyboard() {
    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
}

extension UIImage {
    func resized(maxSide: CGFloat) -> UIImage {
        let scale = min(1, maxSide / max(size.width, size.height))
        let target = CGSize(width: size.width * scale, height: size.height * scale)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: target, format: format).image { _ in draw(in: CGRect(origin: .zero, size: target)) }
    }
}

// MARK: - Resultado

struct ResultCard: View {
    @ObservedObject var m: CalculatorModel
    let result: CalcResult?

    var body: some View {
        if let r = result {
            let cur = m.s.cur
            let fm = { (x: Double) in money(x, cur) }
            let piece = m.piece
            let qty = piece.qty
            let units = "\(qty) \(qty == 1 ? "unidad" : "unidades")"
            VStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    if r.kind == .retail {
                        Text("Precio de venta sugerido").font(.system(size: 13)).foregroundStyle(Color(hex: 0xBFDBFE))
                        Text(fm(r.total)).font(.system(size: 34, weight: .heavy)).foregroundStyle(.white)
                            .minimumScaleFactor(0.5).lineLimit(1)
                        Text(qty == 1 ? "por 1 unidad" : "\(fm(r.unitPrice)) por unidad · \(units)")
                            .font(.system(size: 13)).foregroundStyle(C.primarySoft)
                        if r.minApplied {
                            Text("Se aplicó el precio mínimo (\(fm(r.rawTotal)) quedaba bajo el piso)")
                                .font(.system(size: 12)).foregroundStyle(.white)
                                .padding(.horizontal, 10).padding(.vertical, 4)
                                .background(Color.white.opacity(0.18), in: Capsule()).padding(.top, 6)
                        }
                    } else {
                        Text("Pedido mayorista — rango sugerido").font(.system(size: 13)).foregroundStyle(Color(hex: 0xBFDBFE))
                        Text("\(fm(r.low)) – \(fm(r.high))").font(.system(size: 34, weight: .heavy)).foregroundStyle(.white)
                            .minimumScaleFactor(0.5).lineLimit(1)
                        Text("\(fm(r.unitLow)) a \(fm(r.unitHigh)) por unidad · \(units)")
                            .font(.system(size: 13)).foregroundStyle(C.primarySoft)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(20)
                .background(C.primary, in: RoundedRectangle(cornerRadius: 16))

                if r.kind == .wholesale {
                    CardBox {
                        HStack { NumField(label: "Precio final para el cliente (total)", text: $m.finalPrice, prefix: cur.symbol, integer: cur.decimals == 0) }
                        Hint("El rango es solo una guía: define el total que verá tu cliente en el PDF y en WhatsApp.")
                    }
                }

                CardBox {
                    Text("Desglose del costo").font(.system(size: 16, weight: .bold)).foregroundStyle(C.text)
                    Line(label: "Máquina por unidad", detail: "\(num(piece.hours)) h × \(fm(r.machineRate))/h", value: fm(r.machineUnit))
                    Line(label: "Material por unidad", detail: materialDetail(piece), value: fm(r.materialUnit))
                    Line(label: "Costo por unidad", value: fm(r.unitCost))
                    Line(label: "Costo total (\(units))", value: fm(r.totalCost), bold: true)
                    if r.kind == .retail {
                        Line(label: "Ganancia estimada", detail: "\(num(m.s.multiplier))x el costo", value: fm(r.profit), green: true)
                    } else {
                        Hint("Desde \(WHOLESALE_FROM) unidades el rango usa márgenes de \(num(m.s.wholesaleLow)) % a \(num(m.s.wholesaleHigh)) % sobre el costo.")
                    }
                }
            }
        } else {
            CardBox {
                VStack(spacing: 0) {
                    Text("Tu resultado aparecerá aquí").font(.system(size: 15, weight: .semibold)).foregroundStyle(C.text)
                    Hint("Ingresa los gramos y las horas de la pieza para empezar.").multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity).padding(.vertical, 12)
            }
        }
    }

    private func materialDetail(_ p: Piece) -> String {
        if let mix = p.activeMix {
            return mix.map { "\($0.material.rawValue) \(num($0.grams)) g" }.joined(separator: " + ")
        }
        return "\(num(p.grams)) g × \(money(m.s.price(p.material), m.s.cur))/g (\(p.material.rawValue))"
    }
}

// MARK: - Importar

struct ImportCard: View {
    @ObservedObject var model: ImportModel
    @State private var picking = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("Importar tiempos y filamento").font(.system(size: 16, weight: .bold)).foregroundStyle(C.text)
            Hint("Pega un enlace de MakerWorld o abre un .3mf / .gcode laminado (Bambu Studio, OrcaSlicer, PrusaSlicer, Cura).")
            HStack(spacing: 8) {
                TextField("", text: $model.link, prompt: Text(verbatim: "https://makerworld.com/…/models/…"))
                    .keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .submitLabel(.go).onSubmit { model.readLink(model.link) }
                    .font(.system(size: 14)).inputStyle()
                Button { hideKeyboard(); model.readLink(model.link) } label: {
                    Text("Leer").font(.system(size: 16, weight: .bold)).foregroundStyle(.white)
                        .padding(.horizontal, 18).frame(height: 44)
                        .background(C.primary, in: RoundedRectangle(cornerRadius: 10))
                }
                .disabled(model.busy).opacity(model.busy ? 0.45 : 1)
            }
            .padding(.top, 10)
            Button { picking = true } label: { Text("Abrir archivo .3mf / .gcode").outlineButton(height: 44, fill: true) }
                .disabled(model.busy).opacity(model.busy ? 0.45 : 1).padding(.top, 8)

            if model.busy {
                HStack(spacing: 8) {
                    ProgressView().tint(C.primary)
                    Text(model.loadingURL != nil ? "Leyendo MakerWorld…" : "Leyendo archivo…").font(.system(size: 12)).foregroundStyle(C.muted)
                }
                .padding(.top, 12)
            }
            if let e = model.error {
                Text(e).font(.system(size: 13)).foregroundStyle(C.red).padding(.top, 10)
            }

            if let res = model.result {
                VStack(alignment: .leading, spacing: 0) {
                    Text(res.name).font(.system(size: 15, weight: .bold)).foregroundStyle(C.text).lineLimit(2)
                    Hint("\(res.source == .makerworld ? "Perfiles de MakerWorld" : res.source == .threeMF ? "Proyecto .3mf" : "G-code") · toca uno para usarlo")
                    ForEach(res.options) { o in
                        let on = o.id == model.selected
                        Button { model.apply(res, o) } label: {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(o.title).font(.system(size: 14, weight: .semibold)).foregroundStyle(on ? C.primary : C.text).lineLimit(2)
                                Text(optionMeta(o)).font(.system(size: 12)).foregroundStyle(C.muted)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                            .background(on ? C.primarySoft : .clear, in: RoundedRectangle(cornerRadius: 10))
                            .overlay(RoundedRectangle(cornerRadius: 10).stroke(on ? C.primary : C.border))
                        }
                        .buttonStyle(.plain).padding(.top, 8)
                    }
                    ForEach(model.notes, id: \.self) { n in
                        Text("• \(n)").font(.system(size: 12)).foregroundStyle(C.amber).padding(.top, 8)
                    }
                }
                .padding(.top, 12)
            }

            if let url = model.loadingURL {
                MakerWorldWebView(url: url, onMessage: { model.onMakerWorldMessage($0) }, onError: { model.fail($0) })
                    .frame(width: 1, height: 1).opacity(0).allowsHitTesting(false)
                    .accessibilityHidden(true)
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(C.card, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(C.primary))
        .fileImporter(isPresented: $picking, allowedContentTypes: [.data]) { r in
            switch r {
            case .success(let url): model.importFile(url)
            case .failure(let e): model.fail(e)
            }
        }
    }

    private func optionMeta(_ o: PrintOption) -> String {
        var s = "\(fmtTime(o.seconds)) · \(num(o.grams)) g"
        var types: [String] = []
        for f in o.filaments where !f.type.isEmpty && !types.contains(f.type) { types.append(f.type) }
        if !types.isEmpty { s += " · " + types.joined(separator: " + ") }
        if let p = o.printer { s += " · \(p)" }
        return s
    }
}

// MARK: - Componentes

struct CardBox<Content: View>: View {
    @ViewBuilder let content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(C.card, in: RoundedRectangle(cornerRadius: 16))
            .overlay(RoundedRectangle(cornerRadius: 16).stroke(C.border))
    }
}

struct Card<Content: View>: View {
    let n: Int
    let title: String
    @ViewBuilder let content: Content
    var body: some View {
        CardBox {
            HStack(spacing: 10) {
                Text("\(n)").font(.system(size: 12, weight: .bold)).foregroundStyle(.white)
                    .frame(width: 24, height: 24).background(C.primary, in: Circle())
                Text(title).font(.system(size: 16, weight: .bold)).foregroundStyle(C.text)
            }
            .padding(.bottom, 4)
            content
        }
    }
}

struct Field<Content: View>: View {
    let label: String
    @ViewBuilder let content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label).font(.system(size: 13)).foregroundStyle(C.label)
            content
        }
        .padding(.top, 10)
    }
}

struct Hint: View {
    let text: String
    init(_ t: String) { text = t }
    var body: some View {
        Text(text).font(.system(size: 12)).foregroundStyle(C.muted).padding(.top, 8)
            .fixedSize(horizontal: false, vertical: true)
    }
}

/// Campo numérico ligado a un texto (los datos de la pieza).
struct NumField: View {
    let label: String
    @Binding var text: String
    var prefix: String? = nil
    var unit: String? = nil
    var placeholder: String = ""
    var integer = false

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label).font(.system(size: 13)).foregroundStyle(C.label).lineLimit(1).minimumScaleFactor(0.8)
            HStack(spacing: 2) {
                if let prefix { Text(prefix).font(.system(size: 14)).foregroundStyle(C.muted) }
                TextField(placeholder, text: $text)
                    .keyboardType(integer ? .numberPad : .decimalPad)
                    .font(.system(size: 15)).foregroundStyle(C.text)
                if let unit { Text(unit).font(.system(size: 14)).foregroundStyle(C.muted) }
            }
            .padding(.horizontal, 10).frame(height: 44)
            .overlay(RoundedRectangle(cornerRadius: 10).stroke(C.border))
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 10)
    }
}

/// Campo numérico ligado a un número guardado. Mantiene el texto mientras se escribe ("3," no se pierde).
struct SettingField: View {
    let label: String
    @Binding var value: Double
    var prefix: String? = nil
    var unit: String? = nil
    @State private var text = ""

    var body: some View {
        NumField(label: label, text: $text, prefix: prefix, unit: unit)
            .onAppear { text = num(value) }
            .onChange(of: text) { _, t in
                let v = parseNum(t)
                value = v.isFinite ? v : 0
            }
            .onChange(of: value) { _, v in
                let current = parseNum(text)
                if (current.isFinite ? current : 0) != v { text = num(v) }
            }
    }
}

struct Line: View {
    let label: String
    var detail: String? = nil
    let value: String
    var bold = false
    var green = false

    var body: some View {
        VStack(spacing: 0) {
            if bold { Rectangle().fill(C.text).frame(height: 1).padding(.top, 4) }
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(label).font(.system(size: 14, weight: bold ? .bold : .regular)).foregroundStyle(C.text)
                    if let detail { Text(detail).font(.system(size: 12)).foregroundStyle(C.muted) }
                }
                Spacer()
                Text(value).font(.system(size: bold ? 17 : 15, weight: bold ? .bold : .semibold))
                    .foregroundStyle(green ? C.green : C.text)
            }
            .padding(.vertical, 10)
            if !bold { Rectangle().fill(C.border).frame(height: 1) }
        }
    }
}

extension View {
    func inputStyle() -> some View {
        font(.system(size: 15)).foregroundStyle(C.text)
            .padding(.horizontal, 12).frame(height: 44)
            .overlay(RoundedRectangle(cornerRadius: 10).stroke(C.border))
    }
}

extension Text {
    func outlineButton(height: CGFloat = 46, fill: Bool = false) -> some View {
        font(.system(size: 16, weight: .bold)).foregroundStyle(C.primary)
            .padding(.horizontal, 14).frame(maxWidth: fill ? .infinity : nil, minHeight: height)
            .overlay(RoundedRectangle(cornerRadius: 10).stroke(C.primary))
    }
}

/// Fila de "chips" que salta de línea cuando no caben.
struct FlowLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = arrange(width: proposal.width ?? .infinity, subviews: subviews)
        let height = rows.last.map { $0.y + $0.height } ?? 0
        return CGSize(width: proposal.width ?? rows.map(\.width).max() ?? 0, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for row in arrange(width: bounds.width, subviews: subviews) {
            for (i, x) in zip(row.items, row.xs) {
                subviews[i].place(at: CGPoint(x: bounds.minX + x, y: bounds.minY + row.y), proposal: .unspecified)
            }
        }
    }

    private struct Row { var items: [Int] = []; var xs: [CGFloat] = []; var y: CGFloat = 0; var width: CGFloat = 0; var height: CGFloat = 0 }

    private func arrange(width: CGFloat, subviews: Subviews) -> [Row] {
        var rows: [Row] = []
        var row = Row()
        for (i, v) in subviews.enumerated() {
            let size = v.sizeThatFits(.unspecified)
            if !row.items.isEmpty, row.width + spacing + size.width > width {
                rows.append(row)
                row = Row(y: row.y + row.height + spacing)
            }
            row.xs.append(row.items.isEmpty ? 0 : row.width + spacing)
            row.width = row.items.isEmpty ? size.width : row.width + spacing + size.width
            row.items.append(i)
            row.height = max(row.height, size.height)
        }
        if !row.items.isEmpty { rows.append(row) }
        return rows
    }
}

struct ShareSheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ vc: UIActivityViewController, context: Context) {}
}
