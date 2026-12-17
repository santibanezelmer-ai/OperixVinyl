// Cotizar → Plotter de corte: formulario, resultado y desglose. El cálculo vive en PlotterCalc.kt.

package cl.calculadora3d.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.PlotterForm(vm: CalculatorViewModel, pvm: PlotterViewModel, nvm: NexoraViewModel, openQuote: (String) -> Unit) {
    val cur = vm.s.cur
    val ps = pvm.ps

    // 1 · Trabajo
    Card(1, "El trabajo") {
        Field("Nombre del trabajo") { Input(pvm.name, { pvm.name = it }, "Ej. Poleras curso 4° básico") }
        Field("Descripción — aparece en el presupuesto") { Input(pvm.description, { pvm.description = it }, "Ej. Logo frontal en vinilo textil", lines = 2) }
    }

    // 2 · Máquina
    Card(2, "Plotter") {
        if (ps.machines.isEmpty()) {
            Hint("No hay plotters en el catálogo (Más → Costos y máquinas).")
        } else {
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ps.machines.forEach { m ->
                    val on = m.id == pvm.machineId
                    Text(m.name, fontSize = 13.sp, color = if (on) C.primary else C.text, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.clip(CircleShape).background(if (on) C.primarySoft else Color.Transparent)
                            .border(1.dp, if (on) C.primary else C.border, CircleShape)
                            .clickable { pvm.machineId = m.id }.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
            ps.machine(pvm.machineId)?.let { Hint(machineSummary(it)) }
        }
    }

    // 3 · Diseños (uno por color, material o medida) y cantidad
    Card(3, "Diseños y cantidad") {
        if (ps.materials.isEmpty()) {
            Hint("Todavía no hay materiales. Agrega el rollo que usas con su ancho, largo y precio de compra.")
            LinkText("+ Agregar material", Modifier.padding(top = 6.dp)) { pvm.editMaterial(null) }
        }
        pvm.designs.forEachIndexed { i, d -> if (ps.materials.isNotEmpty()) DesignBox(pvm, d, i, cur) }
        if (ps.materials.isNotEmpty()) {
            LinkText("+ Agregar diseño (otro color, material o medida)", Modifier.padding(top = 6.dp)) { pvm.addDesign() }
            Hint("Cada diseño calcula su propio material y cargo de corte; el precio suma todos.")
        }
        Row(Modifier.padding(top = 4.dp)) { NumField("Unidades del producto", pvm.qty, { pvm.qty = it }, integer = true) }
        Text("Cálculo del material", fontSize = 13.sp, color = C.label, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        Row(Modifier.fillMaxWidth().background(C.bg, RoundedCornerShape(10.dp)).padding(3.dp)) {
            listOf(PlotterMethod.SURFACE to "Por superficie", PlotterMethod.ROLL to "Por rollo").forEach { (m, label) ->
                val on = pvm.method == m
                Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if (on) Color.White else Color.Transparent)
                    .clickable { pvm.method = m }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                    Text(label, color = if (on) C.primary else C.muted, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
        Hint(if (pvm.method == PlotterMethod.SURFACE) "Rápido: cobra solo la superficie del diseño (como el Excel)."
            else "Real: acomoda las piezas en el ancho útil del rollo (separación ${num(ps.spacingCm)} cm, margen ${num(ps.rollMarginCm)} cm) y cobra el largo que se consume.")
        Row { NumField("Desperdicio adicional (fallas, pruebas)", pvm.waste, { pvm.waste = it }, unit = "%", placeholder = "0") }
    }

    // 4 · Mano de obra y extras
    Card(4, "Mano de obra y extras") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumField("Mano de obra", pvm.labor, { pvm.labor = it }, prefix = cur.symbol, placeholder = num(ps.laborPerJob))
            NumField("Tiempo estimado", pvm.hours, { pvm.hours = it }, unit = "h", placeholder = "0")
        }
        Hint("Mano de obra vacía = ${money(ps.laborPerJob, cur)} por trabajo (Costos). El tiempo suma la tarifa por hora, si la configuraste.")
        Text("Materiales adicionales — sin margen", fontSize = 13.sp, color = C.label, modifier = Modifier.padding(top = 14.dp))
        pvm.extras.forEach { e ->
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Input(e.name, { e.name = it }, "Ej. Polera", Modifier.weight(1.4f))
                Input(e.amount, { e.amount = it }, "${cur.symbol} 0", Modifier.weight(1f),
                    keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                Text("✕", color = C.muted, fontSize = 16.sp, modifier = Modifier.clip(CircleShape).clickable { pvm.extras.remove(e) }.padding(8.dp))
            }
        }
        LinkText("+ Agregar adicional", Modifier.padding(top = 6.dp)) { pvm.extras.add(ExtraRow()) }
        Hint("Prenda, cinta de transferencia, bolsa… Se suman al precio tal cual, como la «Camisa» del Excel.")
        Field("Observaciones internas") { Input(pvm.notes, { pvm.notes = it }, "No aparecen en el presupuesto", lines = 2) }
    }

    // Resultado
    when (val o = pvm.outcome(cur.decimals)) {
        null -> CardBox {
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Tu resultado aparecerá aquí", color = C.text, fontWeight = FontWeight.SemiBold)
                Hint(if (ps.materials.isEmpty()) "Agrega un material para empezar." else "Ingresa el ancho y el alto del diseño.", center = true)
            }
        }
        is PlotterOutcome.Error -> CardBox { Text(o.message, color = C.red, fontSize = 14.sp, lineHeight = 19.sp) }
        is PlotterOutcome.Ok -> {
            PlotterResultCards(o.r, pvm.quantity, cur)
            AddToQuoteCard(nvm, vm.s, { nvm.itemPlotter(pvm, cur.decimals) }, openQuote)
            LinkText("Limpiar el formulario para otro trabajo", Modifier.align(Alignment.CenterHorizontally)) { pvm.clearJob() }
        }
    }
}

@Composable
private fun PlotterResultCards(r: PlotterResult, qty: Int, cur: Currency) {
    fun fm(x: Double) = money(x, cur)
    Column(Modifier.fillMaxWidth().padding(top = 4.dp).background(C.primary, RoundedCornerShape(16.dp)).padding(20.dp)) {
        Text("Precio de venta sugerido", color = Color(0xFFBFDBFE), fontSize = 13.sp)
        Text(fm(r.price), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp))
        Text(if (qty == 1) "por 1 unidad" else "${fm(r.unitPrice)} por unidad · $qty unidades", color = C.primarySoft, fontSize = 13.sp,
            modifier = Modifier.padding(top = 4.dp))
        if (r.minApplied) {
            Text("Se aplicó el precio mínimo (${fm(r.rawPrice)} quedaba bajo el piso)", color = Color.White, fontSize = 12.sp,
                modifier = Modifier.padding(top = 10.dp).background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp))
        }
    }
    r.warnings.forEach { CardBox { Text("⚠ $it", color = C.amber, fontSize = 13.sp, lineHeight = 18.sp) } }

    // Consumo del rollo (solo método rollo)
    r.lines.firstOrNull()?.layout?.let { l ->
        val line = r.lines.first()
        SectionCard("Consumo del rollo") {
            Line("Ancho útil", "rollo ${num(line.material.widthCm)} cm, máquina y márgenes", "${num(l.usableWidthCm)} cm")
            Line("Acomodo", if (l.rotated) "diseño girado 90°" else "diseño sin girar", "${l.perRow} por fila · ${l.rows} filas")
            Line("Largo consumido", null, "${num(l.lengthCm)} cm")
            val util = if (l.consumedAreaCm2 > 0) line.theoreticalAreaCm2 / l.consumedAreaCm2 * 100 else 0.0
            Line("Superficie del diseño / consumida", "aprovechamiento ${num(util)} %", "${num(line.theoreticalAreaCm2)} / ${num(l.consumedAreaCm2)} cm²")
        }
    }

    val f = r.lines.firstOrNull()?.factor ?: 1.0
    SectionCard("Desglose") {
        Line("1. Material (superficie del diseño)", "${num(r.lines.sumOf { it.theoreticalAreaCm2 })} cm²", fm(r.materialTheoretical))
        val roll = r.lines.any { it.layout != null }
        if (roll) Line("2a. Desperdicio por acomodo en el rollo", "sobrante del largo consumido", fm(r.geometricWaste))
        Line(if (roll) "2b. Desperdicio adicional" else "2. Desperdicio adicional", "fallas y pruebas", fm(r.extraWaste))
        Line("3. Cargo de corte", "factor total ×${num(f)} = material + corte ×${num(f - 1)}", fm(r.cutCharge))
        Line("4. Materiales adicionales", "sin margen", fm(r.extras))
        Line("5. Mano de obra", null, fm(r.labor))
        Line("6. Gastos de operación", "luz, plancha, otros y uso de máquina", fm(r.operation))
        Line("Costo total", "material + desperdicios + adicionales + mano de obra + operación", fm(r.totalCost), bold = true)
        Line("Margen de ganancia", "sobre material, corte, mano de obra y operación", fm(r.profit))
        Line("Ganancia total", "precio − costo total (incluye cargo de corte)", fm(r.earnings), green = true)
        Line("Precio de venta", null, fm(r.price), bold = true)
    }
}

/** Un diseño: material (se elige de la lista), color, medidas y piezas por unidad. */
@Composable
private fun DesignBox(pvm: PlotterViewModel, d: DesignRow, index: Int, cur: Currency) {
    val ps = pvm.ps
    val many = pvm.designs.size > 1
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().border(1.dp, C.border, RoundedCornerShape(12.dp)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (many) "Diseño ${index + 1}" else "Diseño", fontWeight = FontWeight.SemiBold, color = C.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (many) Text("Quitar", color = C.red, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { pvm.designs.remove(d) }.padding(6.dp))
        }
        val m = ps.material(d.materialId)
        if (m != null && !d.picking) {
            MaterialRow(m, ps, cur, selected = true) { d.picking = true }
            Hint("Toca el material para cambiarlo.")
        } else {
            ps.materials.forEach { x -> MaterialRow(x, ps, cur, selected = x.id == d.materialId) { pvm.selectMaterial(d, x.id) } }
            LinkText("+ Agregar material", Modifier.padding(top = 4.dp)) { pvm.editMaterial(null) }
        }
        Field("Color") { Input(d.color, { d.color = it }, "Ej. Blanco") }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumField("Ancho", d.width, { d.width = it }, unit = "cm", placeholder = "30")
            NumField("Alto", d.height, { d.height = it }, unit = "cm", placeholder = "10")
            NumField("Piezas/u", d.pieces, { d.pieces = it }, integer = true)
        }
    }
}
