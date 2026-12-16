// "Compartir → Calculadora 3D" para enlaces de MakerWorld (desde la app de MakerWorld,
// Bambu Handy o Safari). Abre la app con cl.calculadora3d.app://import?text=<enlace>.
// Los archivos .3mf / .gcode no pasan por aquí: la app los abre directamente
// (aparece en la fila de apps de la hoja de compartir).

import UIKit
import UniformTypeIdentifiers

final class ShareViewController: UIViewController {
    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        Task { await handle() }
    }

    private func handle() async {
        let providers = (extensionContext?.inputItems as? [NSExtensionItem] ?? []).flatMap { $0.attachments ?? [] }
        var text: String?
        for p in providers where text == nil {
            if p.hasItemConformingToTypeIdentifier(UTType.url.identifier),
               let url = try? await p.loadItem(forTypeIdentifier: UTType.url.identifier) as? URL {
                text = url.absoluteString
            } else if p.hasItemConformingToTypeIdentifier(UTType.plainText.identifier),
                      let s = try? await p.loadItem(forTypeIdentifier: UTType.plainText.identifier) as? String {
                text = s
            }
        }
        if let text {
            var c = URLComponents()
            c.scheme = "cl.calculadora3d.app"
            c.host = "import"
            c.queryItems = [URLQueryItem(name: "text", value: text)]
            if let url = c.url { openHostApp(url) }
        }
        extensionContext?.completeRequest(returningItems: nil)
    }

    /// Las extensiones no pueden abrir apps directamente: se busca UIApplication en la cadena de respuesta.
    private func openHostApp(_ url: URL) {
        var r: UIResponder? = self
        while let current = r {
            if let app = current as? UIApplication {
                app.open(url, options: [:], completionHandler: nil)
                return
            }
            r = current.next
        }
    }
}
