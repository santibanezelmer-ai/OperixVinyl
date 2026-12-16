// PDF del presupuesto. El texto y el enlace de WhatsApp están en Quote.swift.

import UIKit

/// Dibuja el presupuesto en un PDF A4 y devuelve la URL del archivo temporal.
func makeQuotePdf(_ q: Quote) throws -> URL {
    let c = q.cur
    let page = CGRect(x: 0, y: 0, width: 595, height: 842) // A4 en puntos
    let margin: CGFloat = 40
    let width = page.width - margin * 2
    let ink = UIColor(red: 0.067, green: 0.094, blue: 0.153, alpha: 1)
    let muted = UIColor(red: 0.42, green: 0.45, blue: 0.5, alpha: 1)
    let line = UIColor(red: 0.9, green: 0.91, blue: 0.92, alpha: 1)
    let primary = UIColor(red: 0.114, green: 0.306, blue: 0.847, alpha: 1)

    func attrs(_ font: UIFont, _ color: UIColor, _ align: NSTextAlignment = .left) -> [NSAttributedString.Key: Any] {
        let p = NSMutableParagraphStyle()
        p.alignment = align
        p.lineBreakMode = .byWordWrapping
        return [.font: font, .foregroundColor: color, .paragraphStyle: p]
    }
    func height(_ text: String, _ font: UIFont, _ w: CGFloat) -> CGFloat {
        ceil((text as NSString).boundingRect(with: CGSize(width: w, height: .greatestFiniteMagnitude),
                                             options: .usesLineFragmentOrigin, attributes: [.font: font], context: nil).height)
    }
    /// Dibuja texto con salto de línea y devuelve su alto.
    @discardableResult
    func draw(_ text: String, _ font: UIFont, _ color: UIColor, x: CGFloat, y: CGFloat, w: CGFloat, align: NSTextAlignment = .left) -> CGFloat {
        let h = height(text, font, w)
        (text as NSString).draw(in: CGRect(x: x, y: y, width: w, height: h + 2), withAttributes: attrs(font, color, align))
        return h
    }

    let url = FileManager.default.temporaryDirectory.appendingPathComponent("Presupuesto-\(fmtDate(q.date)).pdf")
    try UIGraphicsPDFRenderer(bounds: page).writePDF(to: url) { ctx in
        ctx.beginPage()
        var y = margin

        // Encabezado: logo + nombre + datos del negocio
        var textX = margin
        var logoH: CGFloat = 0
        if let data = q.business.logo, let img = UIImage(data: data) {
            let scale = min(140 / img.size.width, 64 / img.size.height, 1)
            let size = CGSize(width: img.size.width * scale, height: img.size.height * scale)
            img.draw(in: CGRect(origin: CGPoint(x: margin, y: y), size: size))
            logoH = size.height
            textX = margin + size.width + 16
        }
        let textW = margin + width - textX
        let name = q.business.businessName.trimmed
        var ty = y + draw(name.isEmpty ? "Presupuesto de impresión 3D" : name, .boldSystemFont(ofSize: 20), ink, x: textX, y: y, w: textW) + 4
        for l in q.contactLines {
            ty += draw(l, .systemFont(ofSize: 11), muted, x: textX, y: ty, w: textW) + 2
        }
        y = max(ty, y + logoH) + 16
        primary.setFill()
        UIRectFill(CGRect(x: margin, y: y, width: width, height: 2))
        y += 22

        // Título del documento, fecha y cliente
        draw("PRESUPUESTO", .boldSystemFont(ofSize: 16), primary, x: margin, y: y, w: width / 2)
        draw("Fecha: \(fmtDate(q.date))", .systemFont(ofSize: 11), muted, x: margin + width / 2, y: y + 3, w: width / 2, align: .right)
        y += 24
        if !q.client.trimmed.isEmpty {
            y += draw("Cliente: \(q.client.trimmed)", .systemFont(ofSize: 12), ink, x: margin, y: y, w: width)
        }
        y += 16

        // Tabla
        let cols: [(String, CGFloat, NSTextAlignment)] = [
            ("PIEZA", 0.34, .left), ("MATERIAL", 0.14, .left), ("CANTIDAD", 0.14, .right),
            ("P. UNITARIO", 0.19, .right), ("SUBTOTAL", 0.19, .right),
        ]
        let values = [q.piece.name.isEmpty ? "Impresión 3D" : q.piece.name, q.piece.material.rawValue,
                      "\(q.piece.qty)", money(q.unitPrice, c), money(q.total, c)]
        func row(_ texts: [String], font: UIFont, color: UIColor, minH: CGFloat) {
            let h = max(minH, cols.indices.map { height(texts[$0], font, width * cols[$0].1 - 16) }.max()! + 22)
            var x = margin
            for (i, col) in cols.enumerated() {
                draw(texts[i], font, color, x: x + 8, y: y + 11, w: width * col.1 - 16, align: col.2)
                x += width * col.1
            }
            y += h
            line.setFill()
            UIRectFill(CGRect(x: margin, y: y, width: width, height: 1))
        }
        row(cols.map(\.0), font: .systemFont(ofSize: 9, weight: .semibold), color: muted, minH: 32)
        row(values, font: .systemFont(ofSize: 13), color: ink, minH: 40)

        y += 18
        y += draw("Total: \(money(q.total, c))", .boldSystemFont(ofSize: 20), primary, x: margin, y: y, w: width, align: .right) + 16

        // Validez y condiciones
        if let v = q.validityLine { y += draw(v, .systemFont(ofSize: 11), ink, x: margin, y: y, w: width) + 8 }
        let notes = q.business.notes.trimmed
        if !notes.isEmpty { y += draw(notes, .systemFont(ofSize: 11), muted, x: margin, y: y, w: width) + 8 }
        draw("Valores en \(c.plural) (\(c.code)).", .systemFont(ofSize: 10), UIColor(white: 0.62, alpha: 1),
             x: margin, y: page.height - margin - 12, w: width)
    }
    return url
}
