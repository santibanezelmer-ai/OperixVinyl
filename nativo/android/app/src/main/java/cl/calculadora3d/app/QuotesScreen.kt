// Sección "Presupuestos": el presupuesto del cálculo actual, cómo lo verá el cliente y cómo enviarlo.
// No hay historial: los presupuestos no se guardan (cada uno se arma con el cálculo actual).

package cl.calculadora3d.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun QuotesScreen(vm: CalculatorViewModel, pvm: PlotterViewModel, go: (Tab) -> Unit) {
    val plotter = vm.process == Process.PLOTTER
    val makeQuote: () -> Quote? = if (plotter) ({ pvm.makeQuote(vm.client, vm.s) }) else vm::makeQuote
    val ready = if (plotter) pvm.outcome(vm.s.cur.decimals) is PlotterOutcome.Ok else vm.result != null
    val quote = makeQuote()
    ScreenColumn("Presupuestos", "Lo que recibe tu cliente, armado con la cotización actual. No incluye tus costos ni tu margen.") {
        ProcessSelector(vm.process, vm::choose)
        Text("Tipo de trabajo: ${vm.process.label}", fontSize = 12.sp, color = C.primary, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.background(C.primarySoft, RoundedCornerShape(999.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
        if (!ready) {
            CardBox {
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Todavía no hay presupuesto", color = C.text, fontWeight = FontWeight.SemiBold)
                    Hint(if (plotter) "Elige material y medidas en Cotizar → Plotter de corte para armarlo."
                        else "Ingresa los gramos y las horas de la pieza en Cotizar para armarlo.", center = true)
                    OutlineBtn("Ir a Cotizar", Modifier.padding(top = 12.dp), height = 44) { go(Tab.CALC) }
                }
            }
        } else {
            SendQuoteCard(vm, makeQuote)
            if (quote != null) {
                SectionCard("Vista previa", "Este es el texto que se copia y se envía por WhatsApp. El PDF lleva los mismos datos y tu logo.") {
                    Text(
                        quoteText(quote), fontSize = 13.sp, lineHeight = 19.sp, color = C.text, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(top = 10.dp).fillMaxWidth().background(C.bg, RoundedCornerShape(10.dp)).padding(12.dp),
                    )
                }
            } else {
                CardBox {
                    Text("Falta el precio final", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.text)
                    Hint("En pedidos mayoristas defines el total que verá tu cliente en Cotizar, bajo el rango sugerido.")
                    LinkText("Ir a Cotizar") { go(Tab.CALC) }
                }
            }
        }

        val s = vm.s
        val name = s.businessName.trim()
        SectionCard("Datos del presupuesto") {
            Text(if (name.isEmpty()) "Sin nombre de negocio todavía" else name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                color = if (name.isEmpty()) C.muted else C.text, modifier = Modifier.padding(top = 8.dp))
            Text("${s.cur.country} · ${s.cur.code} (${s.cur.plural}) · válido " +
                (if (s.validityDays > 0) "${s.validityDays} días" else "sin plazo"), fontSize = 12.sp, color = C.muted)
            LinkText("Editar en Negocio", Modifier.padding(top = 6.dp)) { go(Tab.BUSINESS) }
        }
        Hint("Los presupuestos no se guardan en un historial: cada uno se genera desde la cotización actual.", center = true)
    }
}
