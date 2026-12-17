// Inventario separado por proceso: filamentos (gramos) y rollos de plotter (cm de largo). El disponible es la suma
// de movimientos (compra, consumo, ajuste, pérdida, devolución, reversa).

package cl.calculadora3d.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val FILAMENTS = listOf("PLA", "PETG", "TPU")

private fun qty(x: Double, unit: String) = "${num(x)} $unit"

@Composable
fun InventoryScreen(nvm: NexoraViewModel, pvm: PlotterViewModel, cur: Currency) {
    val d = nvm.data
    var kind by rememberSaveable { mutableStateOf(StockKind.FILAMENT) }
    var q by rememberSaveable { mutableStateOf("") }
    var onlyLow by rememberSaveable { mutableStateOf(false) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    val low = lowStockItems(d).map { it.id }.toSet()
    val list = d.stock.filter { it.kind == kind && it.archived == showArchived && (!onlyLow || it.id in low) }
        .filter { q.isBlank() || listOf(it.name, it.brand, it.color, it.category).any { f -> f.contains(q.trim(), ignoreCase = true) } }
        .sortedBy { it.name.lowercase() }

    ScreenColumn("Inventario", "Materiales separados por proceso. Se descuentan al pasar una orden a producción, no al cotizar.") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StockKind.entries.forEach { k -> Chip("${k.label} (${d.stock.count { it.kind == k && !it.archived }})", kind == k) { kind = k } }
        }
        SearchBox(q, { q = it }, "Buscar material, marca o color")
        ChipRow {
            Chip("Stock bajo (${d.stock.count { it.kind == kind && it.id in low }})", onlyLow) { onlyLow = !onlyLow }
            Chip("Archivados", showArchived) { showArchived = !showArchived }
        }
        PrimaryBtn(if (kind == StockKind.FILAMENT) "+ Agregar filamento" else "+ Agregar rollo de plotter") { nvm.push(Route.StockEdit(null, kind)) }
        if (list.isEmpty()) {
            EmptyState(if (d.stock.none { it.kind == kind }) "Sin materiales todavía" else "Sin resultados",
                if (kind == StockKind.FILAMENT) "Registra tus carretes con su peso y precio para saber cuánto te queda."
                else "Registra tus rollos con su ancho, largo y precio. También se usan como materiales para cotizar.")
        }
        list.forEach { item -> StockRow(d, item, cur) { nvm.push(Route.StockView(item.id)) } }

        // Materiales del catálogo del plotter que todavía no están en el inventario
        if (kind == StockKind.PLOTTER) {
            val missing = pvm.ps.materials.filter { m -> d.stockItem(m.id) == null }
            if (missing.isNotEmpty()) SectionCard("Materiales del catálogo sin inventario", "Sirven para cotizar; agrégalos para llevar su stock.") {
                missing.forEach { m ->
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${m.name}${if (m.color.isNotBlank()) ", ${m.color}" else ""} · ${num(m.widthCm)} × ${num(m.lengthCm)} cm",
                            color = C.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        LinkText("Agregar") {
                            nvm.run(saveStock(nvm.data, StockItem(m.id, StockKind.PLOTTER, m.categoryId, m.name, m.brand, m.color, m.lengthCm,
                                m.widthCm, m.price, m.purchaseDate), nvm.now()) { nvm.newId() }, "${m.name} agregado al inventario")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StockRow(d: NexoraData, item: StockItem, cur: Currency, onClick: () -> Unit) {
    val a = d.available(item.id)
    val st = stockStatus(d, item)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)) {
        ListRow(item.name, listOf(categoryLabel(item), item.brand, item.color).filter { it.isNotBlank() }.joinToString(" · "),
            qty(a, item.unit), { Badge(st, stockColor(st)) }, onClick)
        Bar((a / item.initial).toFloat(), stockColor(st), Modifier.padding(horizontal = 14.dp).padding(top = 4.dp))
    }
}

private fun categoryLabel(i: StockItem) = if (i.kind == StockKind.FILAMENT) i.category
    else DEFAULT_PLOTTER_CATEGORIES.firstOrNull { it.id == i.category }?.name ?: i.category

@Composable
fun StockView(id: String, nvm: NexoraViewModel, cur: Currency) {
    val d = nvm.data
    val item = d.stockItem(id) ?: return SubScreen("Material", "Este material ya no existe.", nvm::pop) {}
    val a = d.available(id)
    val st = stockStatus(d, item)
    var type by rememberSaveable { mutableStateOf(MovementType.PURCHASE) }
    var amount by rememberSaveable { mutableStateOf("") }
    var increase by rememberSaveable { mutableStateOf(true) }
    var reason by rememberSaveable { mutableStateOf("") }

    SubScreen(item.name, listOf(item.kind.label, categoryLabel(item), item.brand, item.color).filter { it.isNotBlank() }.joinToString(" · "), nvm::pop) {
        CardBox {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Disponible", color = C.muted, fontSize = 13.sp)
                    Text(qty(a, item.unit), color = stockColor(st), fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                    Text("de ${qty(item.initial, item.unit)} iniciales", color = C.muted, fontSize = 12.sp)
                }
                Badge(st, stockColor(st))
            }
            Bar((a / item.initial).toFloat(), stockColor(st), Modifier.padding(top = 10.dp))
            if (item.lowStock > 0) Hint("Aviso de stock bajo en ${qty(item.lowStock, item.unit)}.")
        }
        SectionCard("Costos") {
            InfoRow("Precio de compra", money(item.price, cur))
            if (item.kind == StockKind.FILAMENT) InfoRow("Costo por gramo", money(item.costPerUnit, cur).let { if (item.costPerUnit < 1) moneyRate(item.costPerUnit, cur) else it })
            else {
                InfoRow("Ancho del rollo", "${num(item.widthCm)} cm")
                InfoRow("Costo por cm²", moneyRate(item.costPerCm2, cur))
                InfoRow("Costo por metro lineal", money(item.costPerMeter, cur))
            }
            InfoRow("Fecha de compra", item.purchaseDate.ifBlank { "—" })
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LinkText("Editar") { nvm.push(Route.StockEdit(id, item.kind)) }
                LinkText(if (item.archived) "Reactivar" else "Archivar") {
                    nvm.run(setArchived(nvm.data, id, !item.archived, nvm.now()), if (item.archived) "Material reactivado" else "Material archivado")
                }
            }
        }

        SectionCard("Registrar movimiento") {
            Row(Modifier.padding(top = 8.dp)) {
                ChipRow { MovementType.entries.filter { it != MovementType.REVERSAL }.forEach { t -> Chip(t.label, type == t) { type = t } } }
            }
            if (type == MovementType.ADJUSTMENT) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Sumar", increase) { increase = true }; Chip("Restar", !increase) { increase = false }
            }
            Hint(when (type) {
                MovementType.PURCHASE -> "Entra material (otro carrete o rollo igual)."
                MovementType.CONSUMPTION -> "Sale material usado fuera de una orden. Las órdenes descuentan solas."
                MovementType.ADJUSTMENT -> "Corrige el disponible después de pesar o medir."
                MovementType.LOSS -> "Material dañado, fallas de impresión o de corte."
                MovementType.RETURN -> "Vuelve material al inventario (sobrante de un trabajo, cambio del proveedor)."
                MovementType.REVERSAL -> ""
            })
            Row { NumField("Cantidad", amount, { amount = it }, unit = item.unit) }
            LabeledInput("Motivo", reason, { reason = it }, "Ej. Compra en tienda, carrete enredado")
            PrimaryBtn("Registrar", Modifier.padding(top = 12.dp).fillMaxWidth(), enabled = parseNum(amount).let { it.isFinite() && it > 0 }) {
                nvm.movement(id, type, parseNum(amount), increase, reason) { amount = ""; reason = "" }
            }
        }

        Text("Movimientos", fontWeight = FontWeight.Bold, color = C.text, fontSize = 16.sp)
        d.movementsOf(id).forEach { m ->
            CardBox {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.type.label + if (m.reversedById != null) " · revertido" else "", fontWeight = FontWeight.SemiBold, color = C.text, fontSize = 14.sp)
                        Text(fmtDayTime(m.date) + (m.orderId?.let { o -> " · ${d.order(o)?.code ?: "orden"}" } ?: ""), color = C.muted, fontSize = 12.sp)
                        if (m.reason.isNotBlank()) Text(m.reason, color = C.muted, fontSize = 12.sp)
                    }
                    Text((if (m.quantity > 0) "+" else "") + qty(m.quantity, item.unit), fontWeight = FontWeight.Bold,
                        color = if (m.quantity >= 0) C.green else C.red)
                }
                if (m.type != MovementType.REVERSAL && m.reversedById == null) LinkText("Revertir") {
                    nvm.confirm = Confirm("¿Revertir este movimiento?", listOf("Se registra una reversa de ${qty(-m.quantity, item.unit)}. El movimiento original queda en el historial."), "Revertir") {
                        nvm.reverse(m.id)
                    }
                }
            }
        }
    }
}

@Composable
fun StockEditor(id: String?, kind: StockKind, nvm: NexoraViewModel, pvm: PlotterViewModel, cur: Currency) {
    val old = nvm.data.stockItem(id)
    val plotterCats = pvm.ps.categories
    var category by rememberSaveable { mutableStateOf(old?.category ?: if (kind == StockKind.FILAMENT) "PLA" else plotterCats.firstOrNull()?.id ?: "vinilo") }
    var other by rememberSaveable { mutableStateOf(if (kind == StockKind.FILAMENT && old != null && old.category !in FILAMENTS) old.category else "") }
    var name by rememberSaveable { mutableStateOf(old?.name ?: "") }
    var brand by rememberSaveable { mutableStateOf(old?.brand ?: "") }
    var color by rememberSaveable { mutableStateOf(old?.color ?: "") }
    var initial by rememberSaveable { mutableStateOf(old?.initial?.let { num(it) } ?: if (kind == StockKind.FILAMENT) "1000" else "") }
    var width by rememberSaveable { mutableStateOf(old?.widthCm?.takeIf { it > 0 }?.let { num(it) } ?: "") }
    var price by rememberSaveable { mutableStateOf(old?.price?.let { num(it) } ?: "") }
    var date by rememberSaveable { mutableStateOf(old?.purchaseDate ?: "") }
    var low by rememberSaveable { mutableStateOf(old?.lowStock?.takeIf { it > 0 }?.let { num(it) } ?: "") }
    val fil = kind == StockKind.FILAMENT

    fun v(t: String) = parseNum(t).let { if (it.isFinite()) it else 0.0 }
    fun save() {
        val cat = if (fil && category == "Otro") other.trim().ifBlank { "Otro" } else category
        val item = StockItem(id ?: nvm.newId(), kind, cat, name.trim(), brand.trim(), color.trim(), v(initial), v(width), v(price), date.trim(), v(low))
        if (!nvm.run(saveStock(nvm.data, item, nvm.now()) { nvm.newId() }, if (old == null) "Material agregado" else "Cambios guardados")) return
        // Los rollos también son materiales para cotizar en el plotter (mismo id)
        if (!fil) {
            val saved = nvm.data.stockItem(item.id)!!
            val prev = pvm.ps.material(item.id)
            pvm.saveMaterial(PlotterMaterial(item.id, saved.name, saved.category, saved.brand, saved.color, saved.widthCm, saved.initial, saved.price,
                prev?.supplier ?: "", saved.purchaseDate, prev?.notes ?: ""))
        }
        nvm.pop()
    }

    SubScreen(if (old == null) (if (fil) "Nuevo filamento" else "Nuevo rollo de plotter") else "Editar material", null, nvm::pop) {
        CardBox {
            Text("Categoría", fontSize = 13.sp, color = C.label)
            Row(Modifier.padding(top = 6.dp)) {
                ChipRow {
                    if (fil) (FILAMENTS + "Otro").forEach { c -> Chip(c, (category == c) || (c == "Otro" && category !in FILAMENTS)) { category = c } }
                    else plotterCats.forEach { c -> Chip(c.name, category == c.id) { category = c.id } }
                }
            }
            if (fil && category !in FILAMENTS) LabeledInput("Material", other, { other = it }, "Ej. ASA, PLA-CF, resina")
            LabeledInput("Nombre", name, { name = it }, if (fil) "Ej. PLA Bambu negro" else "Ej. Vinilo Oracal 651 blanco")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) { LabeledInput("Marca", brand, { brand = it }) }
                Column(Modifier.weight(1f)) { LabeledInput("Color", color, { color = it }) }
            }
        }
        CardBox {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!fil) NumField("Ancho del rollo", width, { width = it }, unit = "cm", placeholder = "30")
                if (old == null) NumField(if (fil) "Peso inicial" else "Largo inicial", initial, { initial = it }, unit = if (fil) "g" else "cm")
                NumField("Precio de compra", price, { price = it }, prefix = cur.symbol)
            }
            if (old != null) Hint("El ${if (fil) "peso" else "largo"} inicial (${qty(old.initial, old.unit)}) no se cambia: corrige el disponible con un ajuste.")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumField("Aviso de stock bajo", low, { low = it }, unit = if (fil) "g" else "cm", placeholder = "0")
                Column(Modifier.weight(1f)) { LabeledInput("Fecha de compra", date, { date = it }, "dd-mm-aaaa") }
            }
            val ini = if (old != null) old.initial else v(initial)
            if (ini > 0 && v(price) > 0) {
                if (fil) Hint("Costo por gramo: ${moneyRate(v(price) / ini, cur)}")
                else if (v(width) > 0) Hint("Costo por cm²: ${moneyRate(v(price) / (ini * v(width)), cur)} · por metro lineal: ${money(v(price) / ini * 100, cur)}")
            }
            if (!fil) Hint("El rollo también queda en el catálogo de materiales para cotizar en el plotter.")
        }
        PrimaryBtn("Guardar", enabled = name.isNotBlank()) { save() }
    }
}
