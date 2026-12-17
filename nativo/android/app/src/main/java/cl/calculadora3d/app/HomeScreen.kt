// Inicio (panel del mes), Reportes por período y menú Más.

package cl.calculadora3d.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val GRAPHITE = Color(0xFF12141B)

@Composable
fun HomeScreen(vm: CalculatorViewModel, nvm: NexoraViewModel, quote: (Process) -> Unit, openTab: (Tab) -> Unit) {
    val d = nvm.data
    val now = nvm.now()
    val cur = vm.s.cur
    val m = summarize(d, monthPeriod(now), cur.code)
    val month = SimpleDateFormat("MMMM yyyy", Locale("es")).format(Date(now)).replaceFirstChar { it.uppercase() }
    val low = lowStockItems(d)
    fun fm(x: Double) = money(x, cur)

    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth()) {
        ScreenColumn("Inicio", "$month · valores en ${cur.code}") {
            // Encabezado con la identidad NEXORA
            Row(Modifier.fillMaxWidth().background(GRAPHITE, RoundedCornerShape(18.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.mipmap.ic_launcher_foreground), null, Modifier.size(56.dp))
                Column(Modifier.padding(start = 8.dp).weight(1f)) {
                    Text("NEXORA", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, letterSpacing = 2.sp)
                    Text(vm.s.businessName.ifBlank { "Gestión de fabricación" }, color = Color(0xFF9CA3AF), fontSize = 13.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Cobrado del mes", color = Color(0xFF9CA3AF), fontSize = 11.sp)
                    Text(fm(m.collected), color = Color(0xFF22D3EE), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryBtn("+ Cotizar 3D", Modifier.weight(1f)) { quote(Process.PRINT3D) }
                PrimaryBtn("+ Cotizar plotter", Modifier.weight(1f)) { quote(Process.PLOTTER) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Kpi("Presupuestos del mes", m.issued.toString(), if (m.drafts > 0) "${m.drafts} en borrador" else "emitidos") { openTab(Tab.QUOTES) }
                Kpi("Aceptados", m.accepted.toString(), fm(m.acceptedAmount), C.green) { openTab(Tab.QUOTES) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Kpi("Pendientes", countOrders(d, OrderStatus.PENDING).toString(), "órdenes") { nvm.push(Route.Orders) }
                Kpi("En producción", countOrders(d, OrderStatus.IN_PRODUCTION).toString(), "órdenes", C.primary) { nvm.push(Route.Orders) }
                Kpi("Terminadas", countOrders(d, OrderStatus.DONE).toString(), "por entregar", C.green) { nvm.push(Route.Orders) }
            }

            SectionCard("Flujo del mes", "Cada etapa se cuenta por su propia fecha. Solo «Cobrado» es dinero recibido.") {
                Line("Cotizado", "presupuestos emitidos", fm(m.quoted))
                Line("Aceptado", "${num(m.acceptanceRate)} % de los emitidos", fm(m.acceptedAmount))
                Line("Producido", "órdenes terminadas", fm(m.produced))
                Line("Entregado", "órdenes entregadas", fm(m.delivered))
                Line("Cobrado", "pagos registrados", fm(m.collected), bold = true, green = true)
                if (m.otherCurrency > 0) Hint("${m.otherCurrency} presupuestos en otras monedas no se suman (no hay conversión automática).")
            }

            SectionCard("Rentabilidad estimada", "De los presupuestos aceptados este mes, con los costos calculados al cotizar.") {
                Line("Ventas aceptadas", null, fm(m.acceptedAmount))
                Line("Costos estimados", "material, mano de obra, operación", fm(m.acceptedCost))
                Line("Ganancia estimada", "no es ganancia cobrada", fm(m.acceptedProfit), bold = true, green = m.acceptedProfit >= 0)
            }

            SectionCard("Impresión 3D y plotter", "Distribución de lo cotizado este mes.") {
                val tot = m.by3d + m.byPlotter
                if (tot <= 0) Hint("Sin presupuestos emitidos este mes.")
                else {
                    Split("Impresión 3D", m.by3d, tot, C.primary, cur)
                    Split("Plotter de corte", m.byPlotter, tot, Color(0xFF0891B2), cur)
                }
            }

            SectionCard("Stock bajo", if (low.isEmpty()) "Ningún material bajo su aviso." else null) {
                low.forEach { s ->
                    ListRow(s.name, s.kind.label, "${num(d.available(s.id))} ${s.unit}", { Badge(stockStatus(d, s), stockColor(stockStatus(d, s))) }) {
                        nvm.push(Route.StockView(s.id))
                    }
                }
                LinkText("Ir al inventario", Modifier.padding(top = 4.dp)) { openTab(Tab.INVENTORY) }
            }
        }
    }
}

@Composable
private fun Split(label: String, v: Double, total: Double, color: Color, cur: Currency) {
    Column(Modifier.padding(top = 10.dp)) {
        Row {
            Text(label, color = C.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text("${money(v, cur)} · ${num(v * 100 / total)} %", color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
        Bar((v / total).toFloat(), color, Modifier.padding(top = 6.dp))
    }
}

@Composable
fun ReportsScreen(vm: CalculatorViewModel, nvm: NexoraViewModel) {
    val d = nvm.data
    val now = nvm.now()
    val ctx = LocalContext.current
    val cur = vm.s.cur
    var idx by rememberSaveable { mutableStateOf(0) }
    val periods = listOf(monthPeriod(now), monthPeriod(now, -1), yearPeriod(now), ALL_TIME)
    val p = periods[idx]
    val s = summarize(d, p, cur.code)
    fun fm(x: Double) = money(x, cur)
    SubScreen("Reportes", "Valores en ${cur.code}. Cotizado, aceptado, producido, entregado y cobrado se muestran por separado.", nvm::pop) {
        ChipRow { periods.forEachIndexed { i, x -> Chip(x.label, idx == i) { idx = i } } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Kpi("Emitidos", s.issued.toString())
            Kpi("Aceptados", s.accepted.toString(), "${num(s.acceptanceRate)} %", C.green)
        }
        SectionCard("Montos") {
            Line("Cotizado", null, fm(s.quoted))
            Line("Aceptado", null, fm(s.acceptedAmount))
            Line("Costos estimados (aceptados)", null, fm(s.acceptedCost))
            Line("Ganancia estimada", null, fm(s.acceptedProfit))
            Line("Producido", null, fm(s.produced))
            Line("Entregado", null, fm(s.delivered))
            Line("Cobrado", null, fm(s.collected), bold = true, green = true)
            if (s.otherCurrency > 0) Hint("${s.otherCurrency} presupuestos en otras monedas no se incluyen.")
        }
        SectionCard("Por proceso") {
            val tot = s.by3d + s.byPlotter
            if (tot <= 0) Hint("Sin datos en el período.") else {
                Split("Impresión 3D", s.by3d, tot, C.primary, cur); Split("Plotter de corte", s.byPlotter, tot, Color(0xFF0891B2), cur)
            }
        }
        SectionCard("Mejores clientes", "Por monto aceptado en el período.") {
            val top = d.quotes.filter { it.status == QuoteStatus.ACCEPTED && it.currency == cur.code &&
                (p.from == null || it.statusAt >= p.from) && (p.to == null || it.statusAt < p.to) && it.clientName.isNotBlank() }
                .groupBy { it.clientName }.mapValues { (_, l) -> l.sumOf { it.total } }.entries.sortedByDescending { it.value }.take(5)
            if (top.isEmpty()) Hint("Sin presupuestos aceptados con cliente.")
            top.forEach { (n, v) -> Line(n, null, fm(v)) }
        }
        SectionCard("Órdenes (estado actual)") {
            OrderStatus.entries.forEach { st -> Line(st.label, null, countOrders(d, st).toString()) }
        }
        OutlineBtn("Exportar presupuestos (CSV)", Modifier.fillMaxWidth()) { exportQuotesCsv(ctx, d, now) }
    }
}

@Composable
fun MoreScreen(nvm: NexoraViewModel) {
    val d = nvm.data
    ScreenColumn("Más", "Clientes, producción, reportes y configuración.") {
        ListRow("Clientes", "${d.clients.size} guardados") { nvm.push(Route.Clients) }
        ListRow("Órdenes de trabajo", "${d.orders.count { it.status !in listOf(OrderStatus.DELIVERED, OrderStatus.CANCELLED) }} activas") { nvm.push(Route.Orders) }
        ListRow("Reportes", "Cotizado, aceptado, producido, entregado y cobrado") { nvm.push(Route.Reports) }
        ListRow("Costos y máquinas", "Materiales, impresoras 3D, plotters, gastos, mano de obra y márgenes") { nvm.push(Route.Costs) }
        ListRow("Negocio y configuración", "Datos del presupuesto, país y moneda") { nvm.push(Route.Business) }
        ListRow("Respaldo y restauración", "Exporta o recupera tus datos sin servicios externos") { nvm.push(Route.Backup) }
        Hint("NEXORA Calculadora guarda todo en este teléfono. Sin cuentas ni nube.", center = true)
    }
}
