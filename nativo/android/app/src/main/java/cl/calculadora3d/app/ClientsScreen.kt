// Clientes: lista con buscador, ficha (presupuestos y órdenes) y formulario con aviso de duplicados.

package cl.calculadora3d.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ClientsList(nvm: NexoraViewModel) {
    var q by rememberSaveable { mutableStateOf("") }
    val d = nvm.data
    SubScreen("Clientes", "${d.clients.size} ${if (d.clients.size == 1) "cliente guardado" else "clientes guardados"} en el teléfono.", nvm::pop) {
        SearchBox(q, { q = it }, "Buscar por nombre, teléfono o identificación")
        PrimaryBtn("+ Nuevo cliente") { nvm.push(Route.ClientEdit(null)) }
        val list = searchClients(d, q)
        if (d.clients.isEmpty()) EmptyState("Todavía no hay clientes", "Guárdalos aquí o créalos al armar un presupuesto.")
        else if (list.isEmpty()) EmptyState("Sin resultados", "Ningún cliente coincide con «$q».")
        list.forEach { c ->
            val n = d.quotes.count { it.clientId == c.id }
            ListRow(c.name, listOf(c.kind.label, c.phone, c.city).filter { it.isNotBlank() }.joinToString(" · "),
                if (n > 0) "$n presup." else null) { nvm.push(Route.ClientView(c.id)) }
        }
    }
}

@Composable
fun ClientView(id: String, nvm: NexoraViewModel) {
    val d = nvm.data
    val c = d.client(id) ?: return SubScreen("Cliente", "Este cliente ya no existe.", nvm::pop) {}
    val now = nvm.now()
    val quotes = d.quotes.filter { it.clientId == id }.sortedByDescending { it.number }
    val orders = d.orders.filter { it.clientId == id }.sortedByDescending { it.number }
    SubScreen(c.name, c.kind.label, nvm::pop) {
        SectionCard("Datos") {
            val tax = countryOf(d.businessCountry).taxIdLabel
            InfoRow("Identificación", c.taxId.ifBlank { "—" } + if (c.taxId.isNotBlank()) " ($tax)" else "")
            InfoRow("Teléfono", c.phone.ifBlank { "—" })
            InfoRow("Correo", c.email.ifBlank { "—" })
            InfoRow("Dirección", c.address.ifBlank { "—" })
            InfoRow("Ciudad", c.city.ifBlank { "—" })
            InfoRow("País", c.country.ifBlank { "—" })
            if (c.notes.isNotBlank()) InfoRow("Notas", c.notes)
            LinkText("Editar", Modifier.padding(top = 4.dp)) { nvm.push(Route.ClientEdit(id)) }
        }
        val accepted = quotes.filter { it.status == QuoteStatus.ACCEPTED }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Kpi("Presupuestos", quotes.size.toString())
            Kpi("Aceptados", accepted.size.toString(), color = C.green)
            Kpi("Órdenes", orders.size.toString())
        }
        Text("Presupuestos", fontWeight = FontWeight.Bold, color = C.text, fontSize = 16.sp)
        if (quotes.isEmpty()) Hint("Sin presupuestos para este cliente.")
        quotes.forEach { q -> QuoteRow(q, now) { nvm.push(Route.QuoteView(q.id)) } }
        Text("Órdenes de trabajo", fontWeight = FontWeight.Bold, color = C.text, fontSize = 16.sp)
        if (orders.isEmpty()) Hint("Sin órdenes de trabajo.")
        orders.forEach { o -> OrderRow(o) { nvm.push(Route.OrderView(o.id)) } }
    }
}

@Composable
fun ClientEditor(id: String?, forQuote: String?, nvm: NexoraViewModel) {
    val old = nvm.data.client(id)
    var name by rememberSaveable { mutableStateOf(old?.name ?: "") }
    var kind by rememberSaveable { mutableStateOf(old?.kind ?: ClientKind.PERSON) }
    var taxId by rememberSaveable { mutableStateOf(old?.taxId ?: "") }
    var phone by rememberSaveable { mutableStateOf(old?.phone ?: "") }
    var email by rememberSaveable { mutableStateOf(old?.email ?: "") }
    var address by rememberSaveable { mutableStateOf(old?.address ?: "") }
    var city by rememberSaveable { mutableStateOf(old?.city ?: "") }
    var country by rememberSaveable { mutableStateOf(old?.country ?: countryOf(nvm.data.businessCountry).name) }
    var notes by rememberSaveable { mutableStateOf(old?.notes ?: "") }
    val dup = findDuplicateClient(nvm.data, name, phone, taxId, id)

    fun save() {
        val c = Client(id ?: nvm.newId(), name, kind, taxId.trim(), phone.trim(), email.trim(), address.trim(), city.trim(), country.trim(), notes.trim())
        if (!nvm.run(saveClient(nvm.data, c, nvm.now()), if (old == null) "Cliente guardado" else "Cambios guardados")) return
        if (forQuote != null) nvm.run(setClientOnDraft(nvm.data, forQuote, nvm.data.client(c.id), nvm.now()))
        nvm.pop()
    }

    SubScreen(if (old == null) "Nuevo cliente" else "Editar cliente", null, nvm::pop) {
        CardBox {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ClientKind.entries.forEach { k -> Chip(k.label, kind == k) { kind = k } }
            }
            LabeledInput(if (kind == ClientKind.COMPANY) "Razón social o nombre" else "Nombre", name, { name = it }, "Ej. María González")
            LabeledInput("Identificación tributaria — opcional", taxId, { taxId = it }, countryOf(nvm.data.businessCountry).taxIdLabel)
            LabeledInput("Teléfono — opcional", phone, { phone = it }, "+56 9 1234 5678", KeyboardType.Phone)
            LabeledInput("Correo — opcional", email, { email = it }, "correo@ejemplo.com", KeyboardType.Email)
        }
        CardBox {
            LabeledInput("Dirección — opcional", address, { address = it })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.foundation.layout.Column(Modifier.weight(1f)) { LabeledInput("Ciudad", city, { city = it }) }
                androidx.compose.foundation.layout.Column(Modifier.weight(1f)) { LabeledInput("País", country, { country = it }) }
            }
            LabeledInput("Notas — opcional", notes, { notes = it }, "Preferencias, forma de pago…", lines = 3)
        }
        if (dup != null) CardBox {
            Text("Parece que ya existe: ${dup.name}", color = C.amber, fontWeight = FontWeight.SemiBold)
            Hint(listOf(dup.phone, dup.taxId).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Mismo nombre." })
            if (forQuote != null) LinkText("Usar ese cliente en el presupuesto") {
                if (nvm.run(setClientOnDraft(nvm.data, forQuote, dup, nvm.now()), "Cliente asignado")) nvm.pop()
            } else LinkText("Ver su ficha") { nvm.replace(Route.ClientView(dup.id)) }
        }
        PrimaryBtn(if (dup != null) "Guardar de todos modos" else "Guardar", Modifier.fillMaxWidth(), enabled = name.isNotBlank()) { save() }
    }
}
