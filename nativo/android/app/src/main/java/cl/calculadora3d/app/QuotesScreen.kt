// Presupuestos: historial con búsqueda y filtros, detalle, borradores, envío y conversión a orden de trabajo.

package cl.calculadora3d.app

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class DateRange(val label: String) { ALL("Todas las fechas"), MONTH("Este mes"), LAST("Mes anterior"), YEAR("Este año") }

@Composable
fun QuotesScreen(vm: CalculatorViewModel, nvm: NexoraViewModel) {
    val d = nvm.data
    val now = nvm.now()
    val ctx = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf<QuoteStatus?>(null) }
    var range by rememberSaveable { mutableStateOf(DateRange.ALL) }
    var clientId by rememberSaveable { mutableStateOf<String?>(null) }
    val period = when (range) { DateRange.ALL -> ALL_TIME; DateRange.MONTH -> monthPeriod(now); DateRange.LAST -> monthPeriod(now, -1); DateRange.YEAR -> yearPeriod(now) }
    val list = filterQuotes(d, QuoteFilter(query, status, clientId, period.from, period.to), now)
    val clientsWithQuotes = d.quotes.mapNotNull { it.clientId }.distinct().mapNotNull { d.client(it) }.sortedBy { it.name }

    ScreenColumn("Presupuestos", "Historial guardado en el teléfono. Los emitidos conservan sus importes y datos originales.") {
        d.activeDraft?.let { dr ->
            CardBox {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("En preparación · ${dr.code}", fontWeight = FontWeight.Bold, color = C.text, fontSize = 15.sp)
                        Text("${dr.items.size} ${if (dr.items.size == 1) "producto" else "productos"} · ${money(dr.total, currencyOf(dr.currency))}" +
                            if (dr.clientName.isNotBlank()) " · ${dr.clientName}" else " · sin cliente", color = C.muted, fontSize = 13.sp)
                    }
                    Badge("Borrador", C.muted)
                }
                OutlineBtn("Abrir y enviar", Modifier.padding(top = 10.dp).fillMaxWidth(), height = 42) { nvm.push(Route.QuoteView(dr.id)) }
            }
        }
        SearchBox(query, { query = it }, "Buscar por número, cliente o producto")
        ChipRow {
            Chip("Todos", status == null) { status = null }
            QuoteStatus.entries.forEach { s -> Chip(s.label, status == s) { status = if (status == s) null else s } }
        }
        ChipRow { DateRange.entries.forEach { r -> Chip(r.label, range == r) { range = r } } }
        if (clientsWithQuotes.isNotEmpty()) ChipRow {
            Chip("Todos los clientes", clientId == null) { clientId = null }
            clientsWithQuotes.forEach { c -> Chip(c.name, clientId == c.id) { clientId = if (clientId == c.id) null else c.id } }
        }
        if (d.quotes.isEmpty()) {
            EmptyState("Todavía no hay presupuestos", "Calcula un producto en Cotizar y toca «Agregar al presupuesto», o crea uno vacío.",
                "+ Nuevo presupuesto") { nvm.newEmptyDraft(vm.s) }
        } else if (list.isEmpty()) {
            EmptyState("Sin resultados", "Ningún presupuesto coincide con la búsqueda o los filtros.", "Quitar filtros") {
                query = ""; status = null; range = DateRange.ALL; clientId = null
            }
        } else {
            Text("${list.size} ${if (list.size == 1) "presupuesto" else "presupuestos"}", color = C.muted, fontSize = 12.sp)
            list.forEach { q -> QuoteRow(q, now) { nvm.push(Route.QuoteView(q.id)) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineBtn("+ Nuevo presupuesto", Modifier.weight(1f), height = 42) { nvm.newEmptyDraft(vm.s) }
            if (d.quotes.isNotEmpty()) OutlineBtn("Exportar CSV", Modifier.weight(1f), height = 42) { exportQuotesCsv(ctx, d, now) }
        }
    }
}

@Composable
fun QuoteRow(q: QuoteRecord, now: Long, onClick: () -> Unit) {
    val st = q.effectiveStatus(now)
    ListRow("${q.code} · ${q.clientName.ifBlank { "Sin cliente" }}",
        "${fmtDay(q.issuedAt ?: q.createdAt)} · ${q.typeLabel} · ${q.items.size} ${if (q.items.size == 1) "producto" else "productos"}",
        money(q.total, currencyOf(q.currency)), { Badge(st.label, st.color()) }, onClick)
}

@Composable
private fun Divider() = Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(1.dp).background(C.border))

@Composable
fun QuoteDetail(id: String, vm: CalculatorViewModel, nvm: NexoraViewModel, toCalc: () -> Unit) {
    val d = nvm.data
    val q = d.quote(id) ?: return SubScreen("Presupuesto", "Este presupuesto ya no existe.", nvm::pop) {}
    val ctx = LocalContext.current
    val now = nvm.now()
    val cur = currencyOf(q.currency)
    val st = q.effectiveStatus(now)
    val draft = q.status == QuoteStatus.DRAFT
    var askDue by rememberSaveable { mutableStateOf(false) }

    /** Después de enviar un borrador, ofrece marcarlo como enviado. */
    fun afterSend() {
        if (draft && q.items.isNotEmpty()) nvm.confirm = Confirm("¿Marcar ${q.code} como enviado?",
            listOf("Al marcarlo enviado queda fijo: no se puede editar y se conservan sus importes y datos del negocio."), "Marcar enviado", danger = false) {
            nvm.setStatus(q.id, QuoteStatus.SENT, vm.s)
        }
    }

    SubScreen(q.code, "${q.typeLabel} · creado ${fmtDay(q.createdAt)}", nvm::pop) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Badge(st.label, st.color())
            Text("${cur.code} · ${currencyName(cur.code)}", color = C.muted, fontSize = 12.sp)
        }

        SectionCard("Cliente") {
            if (q.clientName.isBlank()) Hint("Sin cliente asignado.")
            else Text(q.clientName, color = C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (draft) LinkText(if (q.clientName.isBlank()) "Elegir cliente" else "Cambiar") { nvm.push(Route.ClientPick(q.id)) }
                if (draft) LinkText("+ Cliente nuevo") { nvm.push(Route.ClientEdit(null, forQuote = q.id)) }
                if (q.clientId != null && d.client(q.clientId) != null) LinkText("Ver ficha") { nvm.push(Route.ClientView(q.clientId)) }
            }
        }

        SectionCard("Productos y servicios") {
            if (q.items.isEmpty()) Hint("Sin productos. Calcula uno en Cotizar y toca «Agregar al presupuesto».")
            q.items.forEachIndexed { i, it ->
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text("${i + 1}. ${it.title}", fontWeight = FontWeight.SemiBold, color = C.text, fontSize = 14.sp)
                        Text(listOf(it.process.label, it.material, it.dimensions).filter { s -> s.isNotBlank() }.joinToString(" · "),
                            color = C.muted, fontSize = 12.sp, lineHeight = 17.sp)
                        if (it.description.isNotBlank()) Text(it.description, color = C.muted, fontSize = 12.sp)
                        Text("${it.quantity} × ${money(it.unitPrice, cur)}", color = C.label, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                        Text("Costo estimado ${money(it.cost, cur)} · solo lo ves tú", color = C.placeholder, fontSize = 11.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(money(it.total, cur), fontWeight = FontWeight.Bold, color = C.text)
                        if (draft) Text("Quitar", color = C.red, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(6.dp)).clickable {
                            nvm.confirm = Confirm("¿Quitar «${it.title}»?", listOf("Se quita del borrador ${q.code}."), "Quitar") {
                                nvm.run(removeItem(nvm.data, q.id, it.id, nvm.now()), "Producto quitado")
                            }
                        }.padding(4.dp))
                    }
                }
                Divider()
            }
            Row(Modifier.padding(top = 12.dp)) {
                Text("Total", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = C.text, modifier = Modifier.weight(1f))
                Text(money(q.total, cur), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = C.primary)
            }
            if (q.items.isNotEmpty()) Text("Ganancia estimada ${money(q.total - q.cost, cur)} · solo la ves tú", color = C.muted, fontSize = 12.sp)
            if (draft) LinkText("+ Agregar más productos desde Cotizar", Modifier.padding(top = 4.dp)) {
                nvm.run(resumeDraft(nvm.data, q.id)); toCalc()
            }
        }

        SectionCard("Observaciones", "Aparecen en el presupuesto que recibe el cliente.") {
            if (draft) Input(q.notes, { t -> nvm.run(editDraft(nvm.data, q.id, nvm.now()) { it.copy(notes = t) }) }, "Ej. Incluye instalación",
                Modifier.padding(top = 8.dp).fillMaxWidth(), lines = 3)
            else Text(q.notes.ifBlank { "—" }, color = C.text, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
        }

        SectionCard("Datos") {
            InfoRow("Creado", fmtDayTime(q.createdAt))
            InfoRow("Emitido", q.issuedAt?.let { fmtDayTime(it) } ?: "Borrador (aún no emitido)")
            InfoRow("Válido hasta", q.validUntil?.let { fmtDay(it) } ?: if (draft) "Se calcula al emitir" else "Sin plazo")
            InfoRow("Negocio", if (draft) "Se copian los datos actuales al emitir" else q.business.name.ifBlank { "—" })
            InfoRow("Moneda", "${cur.code} (${cur.plural})")
        }

        if (q.items.isNotEmpty()) SectionCard("Enviar", "Sin costos ni márgenes. PDF, texto o WhatsApp.") {
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineBtn("PDF", Modifier.weight(1f)) {
                    runCatching { shareFile(ctx, recordPdf(ctx, q, d.logos), "application/pdf", "Compartir presupuesto") }
                        .onSuccess { afterSend() }.onFailure { nvm.toast = "No se pudo crear el PDF: ${it.message}" }
                }
                OutlineBtn("Copiar texto", Modifier.weight(1.3f)) {
                    copyRecord(ctx, q)
                    if (Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, "Presupuesto copiado", Toast.LENGTH_SHORT).show()
                    afterSend()
                }
            }
            PrimaryBtn("Enviar por WhatsApp", Modifier.padding(top = 8.dp).fillMaxWidth(), C.green) {
                if (whatsappRecord(ctx, q)) afterSend() else nvm.toast = "¿Tienes WhatsApp instalado?"
            }
        }

        SectionCard("Estado") {
            if (draft) {
                Hint("Emitir fija los importes y copia los datos actuales del negocio. Para cambiarlo después, duplícalo.")
                PrimaryBtn("Emitir (marcar como enviado)", Modifier.padding(top = 10.dp).fillMaxWidth(), enabled = q.items.isNotEmpty()) {
                    nvm.setStatus(q.id, QuoteStatus.SENT, vm.s)
                }
            } else if (q.orderId != null) {
                val o = d.order(q.orderId)
                Hint("Convertido en orden de trabajo ${o?.code ?: ""}. El estado del presupuesto queda fijo.")
                if (o != null) OutlineBtn("Ver orden ${o.code}", Modifier.padding(top = 10.dp).fillMaxWidth(), height = 42) { nvm.push(Route.OrderView(o.id)) }
            } else {
                Row(Modifier.padding(top = 10.dp)) {
                    ChipRow {
                        listOf(QuoteStatus.SENT, QuoteStatus.ACCEPTED, QuoteStatus.REJECTED, QuoteStatus.EXPIRED).forEach { s ->
                            Chip(s.label, q.status == s) { if (q.status != s) nvm.setStatus(q.id, s, vm.s) }
                        }
                    }
                }
                if (st == QuoteStatus.EXPIRED && q.status == QuoteStatus.SENT) Hint("Pasó su fecha de validez: se muestra como vencido.")
                if (q.status == QuoteStatus.ACCEPTED) {
                    PrimaryBtn("Crear orden de trabajo", Modifier.padding(top = 12.dp).fillMaxWidth(), C.green) { askDue = true }
                    Hint("Te pedirá la fecha estimada de entrega (puedes cancelarla y definirla después).")
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineBtn("Duplicar", Modifier.weight(1f), height = 42) { nvm.duplicate(q.id, vm.s) }
            if (draft) OutlineBtn("Eliminar borrador", Modifier.weight(1f), height = 42) {
                nvm.confirm = Confirm("¿Eliminar ${q.code}?", listOf("El borrador y sus productos se borran. Esta acción no se puede deshacer."), "Eliminar") {
                    if (nvm.run(deleteDraft(nvm.data, q.id), "Borrador eliminado")) nvm.pop()
                }
            }
        }
    }
    if (askDue) DateDialog(null, onDismiss = { askDue = false; nvm.toOrder(q.id, null) }) { due -> askDue = false; nvm.toOrder(q.id, due) }
}

/** Elegir el cliente de un borrador. */
@Composable
fun ClientPicker(quoteId: String, nvm: NexoraViewModel) {
    var q by rememberSaveable { mutableStateOf("") }
    SubScreen("Elegir cliente", null, nvm::pop) {
        SearchBox(q, { q = it }, "Buscar por nombre, teléfono o identificación")
        OutlineBtn("+ Cliente nuevo", Modifier.fillMaxWidth(), height = 42) { nvm.replace(Route.ClientEdit(null, forQuote = quoteId)) }
        val list = searchClients(nvm.data, q)
        if (nvm.data.clients.isEmpty()) Hint("Todavía no hay clientes guardados.")
        else if (list.isEmpty()) Hint("Sin resultados.")
        list.forEach { c ->
            ListRow(c.name, listOf(c.kind.label, c.phone, c.taxId).filter { it.isNotBlank() }.joinToString(" · ")) {
                if (nvm.run(setClientOnDraft(nvm.data, quoteId, c, nvm.now()), "Cliente asignado")) nvm.pop()
            }
        }
        Text("Quitar el cliente del presupuesto", color = C.muted, fontSize = 13.sp, modifier = Modifier.clip(CircleShape).clickable {
            if (nvm.run(setClientOnDraft(nvm.data, quoteId, null, nvm.now()))) nvm.pop()
        }.padding(8.dp))
    }
}
