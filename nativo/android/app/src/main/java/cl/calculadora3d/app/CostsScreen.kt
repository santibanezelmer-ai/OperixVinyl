// Sección "Costos": materiales, impresora, luz, desgaste y márgenes (se guardan en el teléfono).

package cl.calculadora3d.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CostsScreen(vm: CalculatorViewModel, pvm: PlotterViewModel) {
    val cur = vm.s.cur
    val sym = cur.symbol
    var confirmReset by remember { mutableStateOf(false) }

    val plotter = vm.process == Process.PLOTTER
    ScreenColumn("Costos", if (plotter) "Lo que te cuesta cortar en plotter. Valores en ${cur.plural} (${cur.code}); se guardan en este teléfono."
        else "Lo que te cuesta imprimir y cuánto ganas. Se guarda en este teléfono y se usa en cada cálculo. Valores en ${cur.plural} (${cur.code}).") {
        ProcessSelector(vm.process, vm::choose)
        if (plotter) {
            PlotterCosts(pvm, cur)
        } else {
            SectionCard("Materiales de impresión 3D", "Precio por gramo = precio del rollo ÷ gramos del rollo (un rollo de 1 kg tiene 1.000 g).") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Material.entries.forEach { m ->
                        SettingField("${m.name} por gramo", vm.s.price(m), { v -> vm.update { it.copy(pricePerGram = it.pricePerGram + (m to v)) } }, prefix = sym)
                    }
                }
            }

            SectionCard("Impresoras 3D y depreciación") {
                Text("Impresora", fontSize = 13.sp, color = C.label, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
                Chips(vm)
                Hint(if (vm.s.printerPresets) "Elegir un modelo precarga su depreciación (precio de compra ÷ 5.000 h de vida útil)."
                    else "Los valores precargados están en pesos chilenos. Calcula la depreciación: precio de compra ÷ 5.000 h de vida útil.")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingField("Depreciación", vm.s.depreciation, { v -> vm.update { it.copy(depreciation = v) } }, prefix = sym, unit = "/h")
                }
            }

            SectionCard("Electricidad y mantenimiento", "Costo por hora de impresión.") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingField("Electricidad", vm.s.electricity, { v -> vm.update { it.copy(electricity = v) } }, prefix = sym, unit = "/h")
                    SettingField("Desgaste boquilla", vm.s.nozzleWear, { v -> vm.update { it.copy(nozzleWear = v) } }, prefix = sym, unit = "/h")
                }
            }

            SectionCard("Márgenes de impresión 3D") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingField("Multiplicador (1–10 u.)", vm.s.multiplier, { v -> vm.update { it.copy(multiplier = v) } }, unit = "x")
                    SettingField("Precio mínimo pedido", vm.s.minOrder, { v -> vm.update { it.copy(minOrder = v) } }, prefix = sym)
                }
                Hint("Precio = costo × multiplicador (${num(vm.s.multiplier)}x = margen de ${num((vm.s.multiplier - 1) * 100)} %). Mínimo 0 = sin piso.")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingField("Mayorista $WHOLESALE_FROM+ bajo", vm.s.wholesaleLow, { v -> vm.update { it.copy(wholesaleLow = v) } }, unit = "%")
                    SettingField("Mayorista $WHOLESALE_FROM+ alto", vm.s.wholesaleHigh, { v -> vm.update { it.copy(wholesaleHigh = v) } }, unit = "%")
                }
                Hint("Desde $WHOLESALE_FROM unidades el precio es un rango con estos márgenes sobre el costo.")
            }

            CardBox {
                LinkText("Restablecer costos y márgenes de impresión 3D") { confirmReset = true }
                Hint("Vuelve a los valores por defecto. Conserva tu moneda y los datos del negocio.")
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Restablecer") },
            text = { Text("¿Volver costos y márgenes a los valores por defecto?") },
            confirmButton = { TextButton({ vm.resetCosts(); confirmReset = false }) { Text("Restablecer", color = C.red) } },
            dismissButton = { TextButton({ confirmReset = false }) { Text("Cancelar") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(vm: CalculatorViewModel) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PRINTERS.forEach { p ->
            val on = vm.s.printerId == p.id
            Text(
                p.name + if (p.id != "custom" && vm.s.printerPresets) " · ${clp(p.depreciation)}/h" else "",
                fontSize = 13.sp,
                color = if (on) C.primary else C.text,
                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.clip(CircleShape)
                    .background(if (on) C.primarySoft else Color.Transparent)
                    .border(1.dp, if (on) C.primary else C.border, CircleShape)
                    .clickable { vm.selectPrinter(p.id) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

// ---------- Plotter ----------

@Composable
private fun PlotterCosts(pvm: PlotterViewModel, cur: Currency) {
    val ps = pvm.ps
    val sym = cur.symbol
    SectionCard("Materiales de plotter", "Toca uno para editarlo o eliminarlo.") {
        if (ps.materials.isEmpty()) Hint("Todavía no hay materiales.")
        ps.materials.forEach { m -> MaterialRow(m, ps, cur) { pvm.editMaterial(m) } }
        LinkText("+ Agregar material", Modifier.padding(top = 6.dp)) { pvm.editMaterial(null) }
    }

    SectionCard("Plotters de corte", "Las medidas de Cameo 5 y 5 Plus vienen de las fichas oficiales de Silhouette. Completa las que falten con tu manual.") {
        ps.machines.forEach { m -> MachineRow(m) { pvm.editMachine(m) } }
        LinkText("+ Agregar plotter", Modifier.padding(top = 6.dp)) { pvm.editMachine(null) }
    }

    SectionCard("Gastos generales", "Por trabajo, sin importar el tamaño (como en el Excel).") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingField("Luz", ps.electricityPerJob, { v -> pvm.update { it.copy(electricityPerJob = v) } }, prefix = sym)
            SettingField("Plancha", ps.pressPerJob, { v -> pvm.update { it.copy(pressPerJob = v) } }, prefix = sym)
            SettingField("Otros", ps.otherPerJob, { v -> pvm.update { it.copy(otherPerJob = v) } }, prefix = sym)
        }
        Hint("El costo por hora de cada plotter (en su ficha) se suma según el tiempo estimado.")
    }

    SectionCard("Mano de obra") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingField("Por trabajo", ps.laborPerJob, { v -> pvm.update { it.copy(laborPerJob = v) } }, prefix = sym)
            SettingField("Por hora", ps.laborPerHour, { v -> pvm.update { it.copy(laborPerHour = v) } }, prefix = sym, unit = "/h")
        }
        Hint("Por trabajo es el valor sugerido en cada cotización (se puede cambiar ahí). Por hora se multiplica por el tiempo estimado; 0 = no se usa.")
    }

    SectionCard("Márgenes y multiplicadores") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingField("Margen de ganancia", ps.marginPct, { v -> pvm.update { it.copy(marginPct = v) } }, unit = "%")
            SettingField("Precio mínimo", ps.minOrder, { v -> pvm.update { it.copy(minOrder = v) } }, prefix = sym)
        }
        Hint("Margen sobre material, corte, mano de obra y operación (Excel: 50 %). Los adicionales no llevan margen. Mínimo 0 = sin piso.")
        Text("Factor total por categoría", fontSize = 13.sp, color = C.label, modifier = Modifier.padding(top = 14.dp))
        ps.categories.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { c -> SettingField(c.name, c.factor, { v -> pvm.setFactor(c.id, v) }, unit = "×") }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Hint("Factor total = material + cargo de corte. ×3 = material + corte ×2 (vinilo); ×2 = material + corte ×1 (PVC, cartulina).")
    }

    SectionCard("Cálculo por rollo") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingField("Separación", ps.spacingCm, { v -> pvm.update { it.copy(spacingCm = v) } }, unit = "cm")
            SettingField("Margen del rollo", ps.rollMarginCm, { v -> pvm.update { it.copy(rollMarginCm = v) } }, unit = "cm")
        }
        Row { SettingField("Desperdicio adicional sugerido", ps.defaultWastePct, { v -> pvm.update { it.copy(defaultWastePct = v) } }, unit = "%") }
        Hint("Separación entre diseños y margen en cada borde del rollo. El sobrante del acomodo se calcula solo; el desperdicio adicional es para fallas y pruebas.")
    }
}
