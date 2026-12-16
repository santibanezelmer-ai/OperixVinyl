// Presupuesto para el cliente: texto para copiar y WhatsApp. Ninguno incluye costos ni margen.
// Solo usa Foundation, para poder probarlo en la Mac (Tests/run.sh).

import Foundation

struct Quote {
    var piece: Piece
    var unitPrice: Double
    var total: Double
    var client: String
    /// Datos del negocio, moneda, validez y notas.
    var business: Settings
    var date = Date()

    var cur: Currency { business.cur }

    var validUntil: Date? {
        business.validityDays > 0 ? Calendar.current.date(byAdding: .day, value: business.validityDays, to: date) : nil
    }

    /// Líneas de contacto del negocio (ID tributario, teléfono, correo, dirección).
    var contactLines: [String] {
        let b = business
        var lines: [String] = []
        let tax = b.taxId.trimmed
        if !tax.isEmpty { lines.append("\(b.cur.taxIdLabel): \(tax)") }
        let contact = [b.phone.trimmed, b.email.trimmed].filter { !$0.isEmpty }
        if !contact.isEmpty { lines.append(contact.joined(separator: " · ")) }
        if !b.address.trimmed.isEmpty { lines.append(b.address.trimmed) }
        return lines
    }

    var validityLine: String? {
        guard let until = validUntil else { return nil }
        let d = business.validityDays
        return "Válido por \(d) \(d == 1 ? "día" : "días") (hasta el \(fmtDate(until)))."
    }
}

extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
}

func fmtDate(_ d: Date) -> String {
    let f = DateFormatter()
    f.dateFormat = "dd-MM-yyyy"
    return f.string(from: d)
}

/// Texto para el cliente: no incluye costos ni margen.
func quoteText(_ q: Quote) -> String {
    let c = q.cur
    var lines: [String] = []
    let name = q.business.businessName.trimmed
    lines.append(name.isEmpty ? "Presupuesto de impresión 3D" : "Presupuesto — \(name)")
    lines += q.contactLines
    lines.append("")
    if !q.client.trimmed.isEmpty { lines.append("Cliente: \(q.client.trimmed)") }
    if !q.piece.name.isEmpty { lines.append("Pieza: \(q.piece.name)") }
    lines += [
        "Material: \(q.piece.material.rawValue)",
        "Cantidad: \(q.piece.qty)",
        "Precio por unidad: \(money(q.unitPrice, c))",
        "Total: \(money(q.total, c)) (\(c.code))",
        "",
        "Fecha: \(fmtDate(q.date))",
    ]
    if let v = q.validityLine { lines.append(v) }
    let notes = q.business.notes.trimmed
    if !notes.isEmpty { lines += ["", notes] }
    return lines.joined(separator: "\n")
}

func whatsAppURL(_ q: Quote) -> URL {
    var c = URLComponents(string: "https://wa.me/")!
    c.queryItems = [URLQueryItem(name: "text", value: quoteText(q))]
    // "+" en la consulta se leería como espacio: codificarlo
    c.percentEncodedQuery = c.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
    return c.url!
}

