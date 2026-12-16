// Sección "Costos": materiales, impresora, luz, desgaste y márgenes (se guardan en el teléfono).

package cl.calculadora3d.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
fun CostsScreen(vm: CalculatorViewModel) {
    val cur = vm.s.cur
    val sym = cur.symbol
    var confirmReset by remember { mutableStateOf(false) }

    ScreenColumn("Costos", "Lo que te cuesta imprimir y cuánto ganas. Se guarda en este teléfono y se usa en cada cálculo. Valores en ${cur.plural} (${cur.code}).") {
        SectionCard("Materiales", "Precio por gramo = precio del rollo ÷ gramos del rollo (un rollo de 1 kg tiene 1.000 g).") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Material.entries.forEach { m ->
                    SettingField("${m.name} por gramo", vm.s.price(m), { v -> vm.update { it.copy(pricePerGram = it.pricePerGram + (m to v)) } }, prefix = sym)
                }
            }
        }

        SectionCard("Impresora y depreciación") {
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

        SectionCard("Márgenes") {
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
            LinkText("Restablecer costos y márgenes") { confirmReset = true }
            Hint("Vuelve a los valores por defecto. Conserva tu moneda y los datos del negocio.")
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
