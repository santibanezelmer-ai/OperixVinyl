// WKWebView invisible: carga la página de MakerWorld como un navegador y extrae los perfiles.
// MakerWorld no tiene API pública y bloquea servidores, por eso la lectura se hace en el teléfono.

import SwiftUI
import WebKit

struct MakerWorldWebView: UIViewRepresentable {
    let url: URL
    let onMessage: (String) -> Void
    let onError: (Error) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> WKWebView {
        let content = WKUserContentController()
        content.addUserScript(WKUserScript(source: MAKERWORLD_INJECT, injectionTime: .atDocumentEnd, forMainFrameOnly: true))
        content.add(WeakHandler(context.coordinator), name: "mw")
        let config = WKWebViewConfiguration()
        config.userContentController = content
        config.websiteDataStore = .default()
        let web = WKWebView(frame: CGRect(x: 0, y: 0, width: 390, height: 800), configuration: config)
        web.navigationDelegate = context.coordinator
        web.load(URLRequest(url: url))
        return web
    }

    func updateUIView(_ web: WKWebView, context: Context) {
        context.coordinator.parent = self
    }

    static func dismantleUIView(_ web: WKWebView, coordinator: Coordinator) {
        web.stopLoading()
        web.configuration.userContentController.removeScriptMessageHandler(forName: "mw")
    }

    final class Coordinator: NSObject, WKNavigationDelegate, WKScriptMessageHandler {
        var parent: MakerWorldWebView
        private var done = false
        init(_ p: MakerWorldWebView) { parent = p }

        func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) {
            guard !done, let body = message.body as? String else { return }
            done = true
            parent.onMessage(body)
        }

        func webView(_ w: WKWebView, didFailProvisionalNavigation n: WKNavigation!, withError error: Error) {
            fail(error)
        }

        func webView(_ w: WKWebView, didFail n: WKNavigation!, withError error: Error) {
            fail(error)
        }

        private func fail(_ error: Error) {
            if (error as NSError).code == NSURLErrorCancelled || done { return }
            done = true
            parent.onError(ImportError("No se pudo abrir MakerWorld."))
        }
    }

    /// Evita el ciclo de retención entre WKUserContentController y el coordinador.
    private final class WeakHandler: NSObject, WKScriptMessageHandler {
        weak var target: WKScriptMessageHandler?
        init(_ t: WKScriptMessageHandler) { target = t }
        func userContentController(_ c: WKUserContentController, didReceive m: WKScriptMessage) {
            target?.userContentController(c, didReceive: m)
        }
    }
}
