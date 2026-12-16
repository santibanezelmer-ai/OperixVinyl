// Pantalla "Tu negocio": moneda y datos que aparecen en el presupuesto.

import PhotosUI
import SwiftUI

struct BusinessView: View {
    @ObservedObject var m: CalculatorModel
    @Environment(\.dismiss) private var dismiss
    @State private var previousCurrency: String?
    @State private var logoItem: PhotosPickerItem?
    @State private var validity = ""

    var body: some View {
        let cur = m.s.cur
        let logoLabel = m.s.logo == nil ? "+ Subir logo" : "Cambiar logo"
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    Text("Estos datos aparecen en el presupuesto que le envías a tu cliente (PDF, texto o WhatsApp). Quedan guardados en este teléfono.")
                        .font(.system(size: 14)).foregroundStyle(C.muted)

                    CardBox {
                        Text("Moneda").font(.system(size: 16, weight: .bold)).foregroundStyle(C.text)
                        FlowLayout(spacing: 8) {
                            ForEach(CURRENCIES) { c in
                                let on = c.code == m.s.currency
                                Button {
                                    if !on {
                                        previousCurrency = m.s.currency
                                        m.s.currency = c.code
                                    }
                                } label: {
                                    Text("\(c.country) · \(c.code)")
                                        .font(.system(size: 13, weight: on ? .semibold : .regular))
                                        .foregroundStyle(on ? C.primary : C.text)
                                        .padding(.horizontal, 12).padding(.vertical, 8)
                                        .background(on ? C.primarySoft : .clear, in: Capsule())
                                        .overlay(Capsule().stroke(on ? C.primary : C.border))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.top, 10)
                        Hint("Ejemplo: \(money(12345.5, cur)) (\(cur.plural)).")
                        if let prev = previousCurrency {
                            Text("Cambiaste de \(prev) a \(cur.code). Tus costos no se convierten solos: revisa el $/g de cada material, la depreciación, la luz, el desgaste de boquilla y el precio mínimo.")
                                .font(.system(size: 12)).foregroundStyle(C.amber).padding(.top, 8)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }

                    CardBox {
                        Text("Datos del negocio").font(.system(size: 16, weight: .bold)).foregroundStyle(C.text)
                        Field(label: "Nombre del negocio") {
                            TextField("Ej. Taller 3D Ñuñoa", text: $m.s.businessName).inputStyle()
                        }
                        Field(label: "\(cur.taxIdLabel) — opcional") {
                            TextField("", text: $m.s.taxId, prompt: Text(verbatim: "Número de \(cur.taxIdLabel)")).inputStyle()
                        }
                        Field(label: "Teléfono / WhatsApp — opcional") {
                            TextField("", text: $m.s.phone, prompt: Text(verbatim: "Ej. +56 9 1234 5678")).keyboardType(.phonePad).inputStyle()
                        }
                        Field(label: "Correo — opcional") {
                            TextField("", text: $m.s.email, prompt: Text(verbatim: "Ej. ventas@taller3d.com"))
                                .keyboardType(.emailAddress).textInputAutocapitalization(.never).autocorrectionDisabled()
                                .inputStyle()
                        }
                        Field(label: "Dirección o ciudad — opcional") {
                            TextField("", text: $m.s.address, prompt: Text(verbatim: "Ej. Lima, Perú")).inputStyle()
                        }
                        Text("Logo — aparece en el PDF").font(.system(size: 13)).foregroundStyle(C.label).padding(.top, 10)
                        HStack(spacing: 12) {
                            if let data = m.s.logo, let img = UIImage(data: data) {
                                Image(uiImage: img).resizable().scaledToFit().frame(width: 64, height: 64)
                                    .clipShape(RoundedRectangle(cornerRadius: 8))
                                    .overlay(RoundedRectangle(cornerRadius: 8).stroke(C.border))
                            }
                            PhotosPicker(selection: $logoItem, matching: .images) {
                                Text(logoLabel).outlineButton()
                            }
                            if m.s.logo != nil {
                                Button("Quitar") { m.s.logo = nil }.foregroundStyle(C.muted)
                            }
                        }
                        .padding(.top, 6)
                    }

                    CardBox {
                        Text("Condiciones del presupuesto").font(.system(size: 16, weight: .bold)).foregroundStyle(C.text)
                        HStack {
                            NumField(label: "Validez (días)", text: $validity, unit: "días", placeholder: "Sin plazo", integer: true)
                        }
                        Hint("Vacío o 0 = el presupuesto no indica fecha de vencimiento.")
                        Field(label: "Notas o condiciones — opcional") {
                            TextField("Ej. 50 % de anticipo. Entrega en 3 días hábiles. Despacho no incluido.",
                                      text: $m.s.notes, axis: .vertical)
                                .lineLimit(4...8)
                                .font(.system(size: 15)).foregroundStyle(C.text)
                                .padding(12)
                                .overlay(RoundedRectangle(cornerRadius: 10).stroke(C.border))
                        }
                    }
                    Spacer(minLength: 30)
                }
                .padding(16)
            }
            .scrollDismissesKeyboard(.interactively)
            .background(C.bg.ignoresSafeArea())
            .navigationTitle("Tu negocio")
            .navigationBarTitleDisplayMode(.large)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Listo") { dismiss() }.fontWeight(.semibold)
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("Listo") { hideKeyboard() }
                }
            }
        }
        .onAppear { validity = m.s.validityDays > 0 ? String(m.s.validityDays) : "" }
        .onChange(of: validity) { _, t in
            let v = parseNum(t)
            m.s.validityDays = v.isFinite ? min(365, max(0, Int(v))) : 0
        }
        .onChange(of: logoItem) { _, item in
            guard let item else { return }
            Task { @MainActor in
                if let data = try? await item.loadTransferable(type: Data.self), let img = UIImage(data: data) {
                    m.s.logo = img.resized(maxSide: 512).pngData()
                }
                logoItem = nil
            }
        }
    }
}
