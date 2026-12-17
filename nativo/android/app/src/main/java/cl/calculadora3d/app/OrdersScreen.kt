// Órdenes de trabajo: nacen de un presupuesto aceptado. Estados, fechas, avances, materiales y cobro.

package cl.calculadora3d.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class OrderFilter(val label: String, val match: (OrderStatus) -> Boolean) {
    ACTIVE("Activas", { it in listOf(OrderStatus.PENDING, OrderStatus.IN_PRODUCTION, OrderStatus.PAUSED, OrderStatus.DONE) }),
    PENDING("Pendientes", { it == OrderStatus.PENDING }),
    PRODUCTION("En producción", { it == OrderStatus.IN_PRODUCTION }),
    PAUSED("En pausa", { it == OrderStatus.PAUSED }),
    DONE("Terminadas", { it == OrderStatus.DONE }),
    DELIVERED("Entregadas", { it == OrderStatus.DELIVERED }),
    CANCELLED("Canceladas", { it == OrderStatus.CANCELLED }),
    ALL("Todas", { true }),
}

@Composable
fun OrderRow(o: WorkOrder, onClick: () -> Unit) {
    val cur = currencyOf(o.currency)
    val pay = when { o.fullyPaid -> " · cobrada"; o.paidAmount > 0 -> " · abono ${money(o.paidAmount, cur)}"; else -> "" }
    ListRow("${o.code} · ${o.clientName.ifBlank { "Sin cliente" }}",
        "${o.typeLabel} · entrega ${fmtDay(o.dueDate)}$pay", money(o.total, cur), { Badge(o.status.label, o.status.color()) }, onClick)
}

@Composable
fun OrdersList(nvm: NexoraViewModel) {
    var f by rememberSaveable { mutableStateOf(OrderFilter.ACTIVE) }
    var q by rememberSaveable { mutableStateOf("") }
    val d = nvm.data
    val list = d.orders.filter { f.match(it.status) }
        .filter { q.isBlank() || it.code.contains(q, true) || it.clientName.contains(q, true) || it.items.any { i -> i.title.contains(q, true) } }
        .sortedWith(compareBy<WorkOrder> { it.dueDate ?: Long.MAX_VALUE }.thenByDescending { it.number })
    SubScreen("Órdenes de trabajo", "Se crean desde un presupuesto aceptado. Terminado, entregado y cobrado se registran por separado.", nvm::pop) {
        SearchBox(q, { q = it }, "Buscar por número, cliente o producto")
        ChipRow { OrderFilter.entries.forEach { x -> Chip("${x.label} (${d.orders.count { x.match(it.status) }})", f == x) { f = x } } }
        if (d.orders.isEmpty()) EmptyState("Todavía no hay órdenes", "Marca un presupuesto como aceptado y toca «Crear orden de trabajo».")
        else if (list.isEmpty()) EmptyState("Sin órdenes en este filtro", "Prueba con «Todas».")
        list.forEach { o -> OrderRow(o) { nvm.push(Route.OrderView(o.id)) } }
    }
}

@Composable
fun OrderView(id: String, nvm: NexoraViewModel) {
    val d = nvm.data
    val o = d.order(id) ?: return SubScreen("Orden", "Esta orden ya no existe.", nvm::pop) {}
    val cur = currencyOf(o.currency)
    var plan by remember { mutableStateOf<List<PlanLine>?>(null) }
    var cancelAsk by remember { mutableStateOf(false) }
    var dueAsk by remember { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf("") }
    var pay by rememberSaveable { mutableStateOf("") }

    SubScreen(o.code, "${o.typeLabel} · presupuesto P-${o.quoteNumber.toString().padStart(4, '0')}", nvm::pop) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Badge(o.status.label, o.status.color())
            Badge(if (o.fullyPaid) "Cobrada" else if (o.paidAmount > 0) "Pago parcial" else "Sin cobrar", if (o.fullyPaid) C.green else C.amber)
            if (o.stockApplied) Badge("Material descontado", C.primary)
        }

        SectionCard("Avanzar") {
            val next = ORDER_FLOW.getValue(o.status)
            if (next.isEmpty()) Hint("Orden ${o.status.label.lowercase()}: no tiene más estados.")
            Row(Modifier.padding(top = 8.dp)) {
                ChipRow {
                    next.forEach { s ->
                        Chip(s.label, false) {
                            when {
                                s == OrderStatus.IN_PRODUCTION && !o.stockApplied -> plan = planConsumption(nvm.data, id)
                                s == OrderStatus.CANCELLED -> cancelAsk = true
                                else -> nvm.ordersStatus(id, s)
                            }
                        }
                    }
                }
            }
        }

        SectionCard("Trabajo") {
            InfoRow("Cliente", o.clientName.ifBlank { "—" })
            InfoRow("Creada", fmtDay(o.createdAt))
            InfoRow("Inicio", fmtDay(o.startDate))
            InfoRow("Entrega estimada", fmtDay(o.dueDate))
            InfoRow("Terminada", fmtDay(o.finishedAt))
            InfoRow("Entregada", fmtDay(o.deliveredAt))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LinkText("Cambiar fecha de entrega") { dueAsk = true }
                LinkText("Ver presupuesto") { nvm.push(Route.QuoteView(o.quoteId)) }
                if (o.clientId != null && d.client(o.clientId) != null) LinkText("Cliente") { nvm.push(Route.ClientView(o.clientId)) }
            }
        }

        SectionCard("Productos y materiales") {
            o.items.forEach { it ->
                Column(Modifier.padding(top = 10.dp)) {
                    Text("${it.quantity} × ${it.title}", fontWeight = FontWeight.SemiBold, color = C.text, fontSize = 14.sp)
                    Text(listOf(it.process.label, it.material, it.dimensions).filter { s -> s.isNotBlank() }.joinToString(" · "), color = C.muted, fontSize = 12.sp)
                    it.uses.forEach { u -> Text("• ${u.label} — total ${num(u.quantity)} ${u.kind.unit}", color = C.label, fontSize = 12.sp) }
                }
            }
            Hint(if (o.stockApplied) "Los materiales ya se descontaron del inventario." else "Los materiales se descuentan al pasar a «En producción».")
        }

        SectionCard("Cobro", "Cobrado es distinto de entregado.") {
            InfoRow("Total", money(o.total, cur))
            InfoRow("Cobrado", money(o.paidAmount, cur) + (o.paidAt?.let { " (${fmtDay(it)})" } ?: ""))
            InfoRow("Pendiente", money(o.total - o.paidAmount, cur))
            if (!o.fullyPaid && o.status != OrderStatus.CANCELLED) Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Registrar pago", pay, { pay = it }, prefix = cur.symbol, placeholder = num(o.total - o.paidAmount))
                OutlineBtn("Guardar", Modifier.padding(bottom = 0.dp), height = 44) {
                    val v = parseNum(pay).takeIf { it.isFinite() } ?: (o.total - o.paidAmount)
                    if (nvm.run(registerPayment(nvm.data, id, v, nvm.now()), "Pago registrado")) pay = ""
                }
            }
        }

        SectionCard("Avances y observaciones") {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                Input(note, { note = it }, "Ej. Impresas 10 de 20 piezas", Modifier.weight(1f))
                OutlineBtn("Agregar", height = 44) { if (nvm.run(addProgress(nvm.data, id, note, nvm.now()))) note = "" }
            }
            o.progress.sortedByDescending { it.at }.forEach { p ->
                Column(Modifier.padding(top = 8.dp)) {
                    Text(p.text, color = C.text, fontSize = 14.sp)
                    Text(fmtDayTime(p.at), color = C.muted, fontSize = 11.sp)
                }
            }
            if (o.notes.isNotBlank()) Hint("Observaciones del presupuesto: ${o.notes}")
        }
    }

    plan?.let { lines -> ProductionDialog(nvm, lines, onDismiss = { plan = null }) { chosen -> plan = null; nvm.ordersStatus(id, OrderStatus.IN_PRODUCTION, chosen) } }
    if (cancelAsk) {
        var giveBack by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { cancelAsk = false },
            title = { Text("¿Cancelar ${o.code}?") },
            text = {
                Column {
                    Text("La orden queda cancelada y no se puede reabrir.")
                    if (o.stockApplied) Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(giveBack, { giveBack = it }); Text("Devolver al inventario el material descontado")
                    }
                }
            },
            confirmButton = { TextButton({ cancelAsk = false; nvm.ordersStatus(id, OrderStatus.CANCELLED, returnStock = giveBack) }) { Text("Cancelar orden", color = C.red) } },
            dismissButton = { TextButton({ cancelAsk = false }) { Text("Volver") } },
        )
    }
    if (dueAsk) DateDialog(o.dueDate, { dueAsk = false }) { t -> dueAsk = false; nvm.run(updateOrder(nvm.data, id, nvm.now()) { it.copy(dueDate = t) }, "Fecha de entrega actualizada") }
}

/** Confirma de dónde sale cada material antes de descontarlo. */
@Composable
private fun ProductionDialog(nvm: NexoraViewModel, lines: List<PlanLine>, onDismiss: () -> Unit, onConfirm: (List<PlanLine>) -> Unit) {
    val chosen = remember { mutableStateListOf(*lines.toTypedArray()) }
    val d = nvm.data
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pasar a producción") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (chosen.isEmpty()) Text("Esta orden no tiene materiales que descontar.")
                else Text("Se descuenta del inventario (una sola vez):", fontSize = 14.sp)
                chosen.forEachIndexed { i, l ->
                    Column(Modifier.padding(top = 10.dp)) {
                        Text("${l.itemTitle}: ${num(l.use.quantity)} ${l.use.kind.unit} de ${l.use.category}", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        val cands = candidatesFor(d, l.use)
                        if (cands.isEmpty()) Text("No hay material de este tipo en el inventario: no se descuenta.", color = C.amber, fontSize = 12.sp)
                        Row(Modifier.padding(top = 4.dp)) {
                            ChipRow {
                                Chip("No descontar", l.stockId == null) { chosen[i] = l.copy(stockId = null) }
                                cands.forEach { s -> Chip("${s.name} (${num(d.available(s.id))} ${s.unit})", l.stockId == s.id) { chosen[i] = l.copy(stockId = s.id) } }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ onConfirm(chosen.toList()) }) { Text("Iniciar producción", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    )
}
