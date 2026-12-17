// Reglas de negocio de NEXORA como funciones puras sobre NexoraData (sin Android, probadas en la Mac).
// No calculan precios: los ítems llegan ya calculados por los motores de 3D y plotter.

package cl.calculadora3d.app

import java.util.Calendar
import kotlin.math.abs

/** Resultado de una operación: los datos nuevos, un error o advertencias que el usuario debe confirmar. */
data class Op(val data: NexoraData, val error: String? = null, val needsConfirm: List<String> = emptyList()) {
    val ok: Boolean get() = error == null && needsConfirm.isEmpty()
}

private fun NexoraData.fail(msg: String) = Op(this, error = msg)

private fun norm(s: String) = s.lowercase().trim().replace(Regex("\\s+"), " ")
private fun digits(s: String) = s.filter { it.isDigit() }
private fun taxKey(s: String) = s.uppercase().filter { it.isLetterOrDigit() }

// ---------- Clientes ----------

/** Cliente existente que parece el mismo: igual nombre, teléfono o identificación tributaria. */
fun findDuplicateClient(d: NexoraData, name: String, phone: String, taxId: String, exceptId: String? = null): Client? =
    d.clients.firstOrNull { c ->
        c.id != exceptId && (
            (name.isNotBlank() && norm(c.name) == norm(name)) ||
                (digits(phone).length >= 7 && digits(c.phone).endsWith(digits(phone).takeLast(8))) ||
                (taxKey(taxId).length >= 5 && taxKey(c.taxId) == taxKey(taxId))
            )
    }

fun saveClient(d: NexoraData, c: Client, now: Long): Op {
    if (c.name.isBlank()) return d.fail("El cliente necesita un nombre.")
    val exists = d.clients.any { it.id == c.id }
    val saved = c.copy(name = c.name.trim(), createdAt = if (exists) d.client(c.id)!!.createdAt else now, updatedAt = now)
    val clients = if (exists) d.clients.map { if (it.id == c.id) saved else it } else d.clients + saved
    // El nombre copiado en borradores se actualiza; los presupuestos emitidos conservan el original
    val quotes = d.quotes.map { if (it.clientId == c.id && it.status == QuoteStatus.DRAFT) it.copy(clientName = saved.name) else it }
    return Op(d.copy(clients = clients, quotes = quotes))
}

fun searchClients(d: NexoraData, query: String): List<Client> {
    val q = norm(query)
    val list = d.clients.sortedBy { norm(it.name) }
    if (q.isEmpty()) return list
    return list.filter { c ->
        norm(c.name).contains(q) || (digits(q).length >= 3 && digits(c.phone).contains(digits(q))) || taxKey(c.taxId).contains(taxKey(q).ifEmpty { "\u0000" })
    }
}

// ---------- Presupuestos ----------

/** Copia los datos actuales del negocio. El logo se guarda una sola vez, identificado por su contenido. */
fun businessSnapshot(s: Settings, country: String, logos: Map<String, String>, logoB64: String?): Pair<BusinessSnapshot, Map<String, String>> {
    val c = countryOf(country)
    val ref = logoB64?.let { "logo-" + sha256(it).take(16) }
    val snap = BusinessSnapshot(s.businessName.trim(), c.code, c.taxIdLabel, s.taxId.trim(), s.phone.trim(), s.email.trim(),
        s.address.trim(), s.validityDays, s.notes.trim(), ref)
    return snap to (if (ref != null) logos + (ref to logoB64!!) else logos)
}

fun newDraft(d: NexoraData, s: Settings, logoB64: String?, now: Long, ids: () -> String): Pair<NexoraData, QuoteRecord> {
    val (snap, logos) = businessSnapshot(s, d.businessCountry, d.logos, logoB64)
    val q = QuoteRecord(ids(), d.quoteSeq + 1, now, now, currency = s.currency, business = snap)
    return d.copy(quotes = d.quotes + q, quoteSeq = d.quoteSeq + 1, activeDraftId = q.id, logos = logos) to q
}

/** Suma un ítem al presupuesto en preparación (lo crea si no hay). No mezcla monedas. */
fun addItemToDraft(d: NexoraData, s: Settings, item: QuoteItem, logoB64: String?, now: Long, ids: () -> String): Op {
    var data = d
    var draft = d.activeDraft
    if (draft == null) newDraft(d, s, logoB64, now, ids).let { (nd, q) -> data = nd; draft = q }
    val q = draft!!
    if (q.items.isNotEmpty() && q.currency != s.currency)
        return d.fail("El presupuesto ${q.code} está en ${q.currency} y la moneda actual es ${s.currency}. Emítelo o cambia la moneda antes de agregar.")
    return Op(data.copy(quotes = data.quotes.map { if (it.id == q.id) it.copy(items = it.items + item, currency = s.currency, updatedAt = now) else it }))
}

fun editDraft(d: NexoraData, id: String, now: Long, f: (QuoteRecord) -> QuoteRecord): Op {
    val q = d.quote(id) ?: return d.fail("El presupuesto no existe.")
    if (q.status != QuoteStatus.DRAFT) return d.fail("Solo se pueden editar borradores. Duplica el presupuesto para cambiarlo.")
    return Op(d.copy(quotes = d.quotes.map { if (it.id == id) f(it).copy(updatedAt = now) else it }))
}

fun setClientOnDraft(d: NexoraData, quoteId: String, client: Client?, now: Long): Op =
    editDraft(d, quoteId, now) { it.copy(clientId = client?.id, clientName = client?.name ?: "") }

fun removeItem(d: NexoraData, quoteId: String, itemId: String, now: Long): Op =
    editDraft(d, quoteId, now) { q -> q.copy(items = q.items.filterNot { it.id == itemId }) }

fun deleteDraft(d: NexoraData, id: String): Op {
    val q = d.quote(id) ?: return d.fail("El presupuesto no existe.")
    if (q.status != QuoteStatus.DRAFT) return d.fail("Solo se pueden eliminar borradores; los emitidos quedan en el historial.")
    return Op(d.copy(quotes = d.quotes.filterNot { it.id == id }, activeDraftId = d.activeDraftId.takeIf { it != id }))
}

fun resumeDraft(d: NexoraData, id: String): Op {
    val q = d.quote(id) ?: return d.fail("El presupuesto no existe.")
    if (q.status != QuoteStatus.DRAFT) return d.fail("Solo se pueden editar borradores.")
    return Op(d.copy(activeDraftId = id))
}

/**
 * Cambia el estado. Al dejar de ser borrador se copia por última vez el negocio y queda fijo (importes y datos
 * comerciales no cambian después). Un presupuesto con orden de trabajo ya no cambia de estado.
 */
fun setQuoteStatus(d: NexoraData, id: String, status: QuoteStatus, s: Settings, logoB64: String?, now: Long): Op {
    val q = d.quote(id) ?: return d.fail("El presupuesto no existe.")
    if (status == q.status) return Op(d)
    if (status == QuoteStatus.DRAFT) return d.fail("Un presupuesto emitido no vuelve a borrador. Usa Duplicar para editarlo.")
    if (q.orderId != null) return d.fail("Este presupuesto ya tiene la orden de trabajo asociada; su estado no cambia.")
    if (q.items.isEmpty()) return d.fail("Agrega al menos un producto antes de emitir el presupuesto.")
    var data = d
    var updated = q.copy(status = status, statusAt = now, updatedAt = now)
    if (q.status == QuoteStatus.DRAFT) {
        val (snap, logos) = businessSnapshot(s, d.businessCountry, d.logos, logoB64)
        updated = updated.copy(business = snap, issuedAt = now)
        data = data.copy(logos = logos, activeDraftId = d.activeDraftId.takeIf { it != id })
    }
    return Op(data.copy(quotes = data.quotes.map { if (it.id == id) updated else it }))
}

/** Copia como borrador nuevo (número nuevo) con los datos actuales del negocio; queda como el presupuesto en preparación. */
fun duplicateQuote(d: NexoraData, id: String, s: Settings, logoB64: String?, now: Long, ids: () -> String): Pair<Op, String?> {
    val q = d.quote(id) ?: return d.fail("El presupuesto no existe.") to null
    val (snap, logos) = businessSnapshot(s, d.businessCountry, d.logos, logoB64)
    val copy = QuoteRecord(ids(), d.quoteSeq + 1, now, now, null, q.clientId, d.client(q.clientId)?.name ?: q.clientName,
        q.items.map { it.copy(id = ids()) }, q.currency, snap, q.notes)
    return Op(d.copy(quotes = d.quotes + copy, quoteSeq = d.quoteSeq + 1, activeDraftId = copy.id, logos = logos)) to copy.id
}

data class QuoteFilter(
    val query: String = "",
    val status: QuoteStatus? = null,
    val clientId: String? = null,
    val from: Long? = null,
    val to: Long? = null,
)

fun filterQuotes(d: NexoraData, f: QuoteFilter, now: Long): List<QuoteRecord> {
    val q = norm(f.query)
    return d.quotes.filter { r ->
        (f.status == null || r.effectiveStatus(now) == f.status) &&
            (f.clientId == null || r.clientId == f.clientId) &&
            (f.from == null || r.createdAt >= f.from) && (f.to == null || r.createdAt < f.to) &&
            (q.isEmpty() || norm(r.code).contains(q) || norm(r.clientName).contains(q) ||
                r.items.any { norm(it.title).contains(q) || norm(it.material).contains(q) } || norm(r.notes).contains(q))
    }.sortedByDescending { it.number }
}

// ---------- Inventario ----------

/** Guarda un material. Al crearlo registra la compra inicial; después el disponible solo cambia con movimientos. */
fun saveStock(d: NexoraData, item: StockItem, now: Long, ids: () -> String): Op {
    if (item.name.isBlank()) return d.fail("El material necesita un nombre.")
    if (!(item.initial > 0)) return d.fail(if (item.kind == StockKind.FILAMENT) "Indica el peso inicial en gramos." else "Indica el largo inicial del rollo.")
    if (item.kind == StockKind.PLOTTER && !(item.widthCm > 0)) return d.fail("Indica el ancho del rollo.")
    if (item.price < 0) return d.fail("El precio no puede ser negativo.")
    val old = d.stockItem(item.id)
    if (old == null) {
        val saved = item.copy(createdAt = now, updatedAt = now)
        val buy = StockMovement(ids(), saved.id, MovementType.PURCHASE, saved.initial, now, "Compra inicial")
        return Op(d.copy(stock = d.stock + saved, movements = d.movements + buy))
    }
    val saved = item.copy(initial = old.initial, createdAt = old.createdAt, updatedAt = now)
    return Op(d.copy(stock = d.stock.map { if (it.id == item.id) saved else it }))
}

fun setArchived(d: NexoraData, id: String, archived: Boolean, now: Long): Op =
    Op(d.copy(stock = d.stock.map { if (it.id == id) it.copy(archived = archived, updatedAt = now) else it }))

/**
 * Registra un movimiento. [amount] es positivo; el tipo define si entra o sale (en un ajuste, [increase] lo decide).
 * Si el disponible quedaría negativo, pide confirmación salvo que [allowNegative].
 */
fun addMovement(
    d: NexoraData, itemId: String, type: MovementType, amount: Double, increase: Boolean, reason: String,
    now: Long, ids: () -> String, allowNegative: Boolean = false, orderId: String? = null,
): Op {
    val item = d.stockItem(itemId) ?: return d.fail("El material no existe.")
    if (type == MovementType.REVERSAL) return d.fail("Las reversas se hacen desde el movimiento original.")
    if (!(amount > 0)) return d.fail("Indica una cantidad mayor que cero.")
    val sign = if (type.sign != 0) type.sign else if (increase) 1 else -1
    val q = sign * amount
    val after = d.available(itemId) + q
    if (after < -1e-9 && !allowNegative)
        return Op(d, needsConfirm = listOf("${item.name} quedaría en ${num(after)} ${item.unit} (negativo)."))
    val m = StockMovement(ids(), itemId, type, q, now, reason.trim(), orderId)
    return Op(d.copy(movements = d.movements + m))
}

/** Anula un movimiento con otro opuesto (no se borra nada). Cada movimiento se puede revertir una sola vez. */
fun reverseMovement(d: NexoraData, movementId: String, reason: String, now: Long, ids: () -> String, allowNegative: Boolean = false): Op {
    val m = d.movements.firstOrNull { it.id == movementId } ?: return d.fail("El movimiento no existe.")
    if (m.type == MovementType.REVERSAL) return d.fail("Una reversa no se puede revertir.")
    if (m.reversedById != null) return d.fail("Este movimiento ya fue revertido.")
    val after = d.available(m.itemId) - m.quantity
    val item = d.stockItem(m.itemId)
    if (after < -1e-9 && !allowNegative) return Op(d, needsConfirm = listOf("${item?.name ?: "El material"} quedaría en ${num(after)} ${item?.unit ?: ""} (negativo)."))
    val r = StockMovement(ids(), m.itemId, MovementType.REVERSAL, -m.quantity, now,
        reason.trim().ifEmpty { "Reversa de ${m.type.label.lowercase()}" }, m.orderId, reversesId = m.id)
    return Op(d.copy(movements = d.movements.map { if (it.id == m.id) it.copy(reversedById = r.id) else it } + r))
}

fun lowStockItems(d: NexoraData): List<StockItem> =
    d.stock.filter { !it.archived && it.lowStock > 0 && d.available(it.id) <= it.lowStock + 1e-9 }

fun stockStatus(d: NexoraData, item: StockItem): String {
    val a = d.available(item.id)
    return when {
        a < -1e-9 -> "Negativo"
        a <= 1e-9 -> "Agotado"
        item.lowStock > 0 && a <= item.lowStock -> "Stock bajo"
        else -> "Disponible"
    }
}

// ---------- Órdenes de trabajo ----------

fun createOrder(d: NexoraData, quoteId: String, dueDate: Long?, now: Long, ids: () -> String): Pair<Op, String?> {
    val q = d.quote(quoteId) ?: return d.fail("El presupuesto no existe.") to null
    if (q.status != QuoteStatus.ACCEPTED) return d.fail("Solo un presupuesto aceptado se convierte en orden de trabajo.") to null
    if (q.orderId != null) return d.fail("Este presupuesto ya tiene su orden de trabajo (${d.order(q.orderId)?.code ?: ""}).") to null
    val o = WorkOrder(ids(), d.orderSeq + 1, q.id, q.number, q.clientId, q.clientName, q.items, q.currency,
        createdAt = now, dueDate = dueDate, notes = q.notes)
    return Op(d.copy(orders = d.orders + o, orderSeq = d.orderSeq + 1,
        quotes = d.quotes.map { if (it.id == q.id) it.copy(orderId = o.id, updatedAt = now) else it })) to o.id
}

/** Material a descontar al pasar a producción: qué se usa, de dónde y cuánto queda. */
data class PlanLine(val itemTitle: String, val use: MaterialUse, val stockId: String?)

/** Propone de dónde sale cada material: el rollo indicado o el carrete/rollo de la misma categoría con más disponible. */
fun planConsumption(d: NexoraData, orderId: String): List<PlanLine> {
    val o = d.order(orderId) ?: return emptyList()
    return o.items.flatMap { item ->
        item.uses.filter { it.quantity > 0 }.map { u ->
            val chosen = u.stockId?.takeIf { id -> d.stockItem(id)?.archived == false }
                ?: candidatesFor(d, u).firstOrNull()?.id
            PlanLine(item.title, u, chosen)
        }
    }
}

fun candidatesFor(d: NexoraData, u: MaterialUse): List<StockItem> =
    d.stock.filter { !it.archived && it.kind == u.kind }
        .sortedWith(compareByDescending<StockItem> { norm(it.category) == norm(u.category) }.thenByDescending { d.available(it.id) })

val ORDER_FLOW = mapOf(
    OrderStatus.PENDING to listOf(OrderStatus.IN_PRODUCTION, OrderStatus.CANCELLED),
    OrderStatus.IN_PRODUCTION to listOf(OrderStatus.PAUSED, OrderStatus.DONE, OrderStatus.CANCELLED),
    OrderStatus.PAUSED to listOf(OrderStatus.IN_PRODUCTION, OrderStatus.CANCELLED),
    OrderStatus.DONE to listOf(OrderStatus.DELIVERED, OrderStatus.IN_PRODUCTION),
    OrderStatus.DELIVERED to emptyList(),
    OrderStatus.CANCELLED to emptyList(),
)

/**
 * Cambia el estado de una orden.
 * - Primera vez en producción: descuenta los materiales de [plan] (una sola vez, marcado con stockApplied).
 * - Cancelar con [returnStock]: revierte los consumos de la orden que no se hayan revertido.
 */
fun setOrderStatus(
    d: NexoraData, orderId: String, status: OrderStatus, now: Long, ids: () -> String,
    plan: List<PlanLine> = emptyList(), allowNegative: Boolean = false, returnStock: Boolean = false,
): Op {
    val o = d.order(orderId) ?: return d.fail("La orden no existe.")
    if (status !in ORDER_FLOW.getValue(o.status)) return d.fail("Una orden ${o.status.label.lowercase()} no puede pasar a ${status.label.lowercase()}.")
    var data = d
    var u = o.copy(status = status, updatedAt = now)
    if (status == OrderStatus.IN_PRODUCTION && !o.stockApplied) {
        val needs = plan.filter { it.stockId != null }.groupBy { it.stockId!! }.mapValues { (_, l) -> l.sumOf { it.use.quantity } }
        val negatives = needs.mapNotNull { (id, qty) ->
            val item = d.stockItem(id) ?: return d.fail("Un material elegido ya no existe.")
            val after = d.available(id) - qty
            if (after < -1e-9) "${item.name}: hay ${num(d.available(id))} ${item.unit}, se necesitan ${num(qty)}." else null
        }
        if (negatives.isNotEmpty() && !allowNegative) return Op(d, needsConfirm = negatives)
        val moves = plan.filter { it.stockId != null && it.use.quantity > 0 }.map {
            StockMovement(ids(), it.stockId!!, MovementType.CONSUMPTION, -it.use.quantity, now, "${o.code} · ${it.itemTitle}", o.id)
        }
        data = data.copy(movements = data.movements + moves)
        u = u.copy(stockApplied = true)
    }
    if (status == OrderStatus.IN_PRODUCTION && u.startDate == null) u = u.copy(startDate = now)
    if (status == OrderStatus.DONE) u = u.copy(finishedAt = now)
    if (status == OrderStatus.DELIVERED) u = u.copy(deliveredAt = now)
    if (status == OrderStatus.CANCELLED && returnStock && o.stockApplied) {
        var md = data
        md.movements.filter { it.orderId == o.id && it.type == MovementType.CONSUMPTION && it.reversedById == null }.forEach { m ->
            md = reverseMovement(md, m.id, "${o.code} cancelada: material devuelto", now, ids, allowNegative = true).data
        }
        data = md
        u = u.copy(stockApplied = false)
    }
    u = u.copy(progress = u.progress + ProgressNote(now, "Estado: ${status.label}"))
    return Op(data.copy(orders = data.orders.map { if (it.id == o.id) u else it }))
}

fun addProgress(d: NexoraData, orderId: String, text: String, now: Long): Op {
    if (text.isBlank()) return d.fail("Escribe el avance.")
    return Op(d.copy(orders = d.orders.map { if (it.id == orderId) it.copy(progress = it.progress + ProgressNote(now, text.trim()), updatedAt = now) else it }))
}

fun updateOrder(d: NexoraData, orderId: String, now: Long, f: (WorkOrder) -> WorkOrder): Op =
    Op(d.copy(orders = d.orders.map { if (it.id == orderId) f(it).copy(updatedAt = now) else it }))

/** Registra un pago (cobrado es distinto de entregado). No permite cobrar más que el total. */
fun registerPayment(d: NexoraData, orderId: String, amount: Double, now: Long): Op {
    val o = d.order(orderId) ?: return d.fail("La orden no existe.")
    if (!(amount > 0)) return d.fail("Indica un monto mayor que cero.")
    if (o.paidAmount + amount > o.total + 0.005) return d.fail("El pago supera lo pendiente (${num(o.total - o.paidAmount)}).")
    return updateOrder(d, orderId, now) { it.copy(paidAmount = it.paidAmount + amount, paidAt = now,
        progress = it.progress + ProgressNote(now, "Pago registrado: ${num(amount)}")) }
}

// ---------- Panel y reportes ----------

data class Period(val label: String, val from: Long?, val to: Long?)

fun monthPeriod(now: Long, offset: Int = 0): Period {
    val c = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); add(Calendar.MONTH, offset) }
    val from = c.timeInMillis
    c.add(Calendar.MONTH, 1)
    return Period(if (offset == 0) "Este mes" else "Mes anterior", from, c.timeInMillis)
}

fun yearPeriod(now: Long): Period {
    val c = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    val from = c.timeInMillis
    c.add(Calendar.YEAR, 1)
    return Period("Este año", from, c.timeInMillis)
}

val ALL_TIME = Period("Todo", null, null)

/**
 * Resumen de un período en una moneda. Cotizado ≠ aceptado ≠ producido ≠ entregado ≠ cobrado: cada cifra se cuenta
 * por su propia fecha. Lo que está en otra moneda se cuenta aparte (no se convierte).
 */
data class Summary(
    val issued: Int,
    val drafts: Int,
    val quoted: Double,
    val accepted: Int,
    val acceptedAmount: Double,
    val acceptedCost: Double,
    val produced: Double,
    val delivered: Double,
    val collected: Double,
    val by3d: Double,
    val byPlotter: Double,
    val otherCurrency: Int,
) {
    val acceptedProfit: Double get() = acceptedAmount - acceptedCost
    val acceptanceRate: Double get() = if (issued > 0) accepted * 100.0 / issued else 0.0
}

fun summarize(d: NexoraData, p: Period, currency: String): Summary {
    fun inP(t: Long?) = t != null && (p.from == null || t >= p.from) && (p.to == null || t < p.to)
    val issued = d.quotes.filter { it.status != QuoteStatus.DRAFT && inP(it.issuedAt) }
    val mine = issued.filter { it.currency == currency }
    val accepted = d.quotes.filter { it.status == QuoteStatus.ACCEPTED && inP(it.statusAt) && it.currency == currency }
    val orders = d.orders.filter { it.currency == currency && it.status != OrderStatus.CANCELLED }
    return Summary(
        issued = issued.size,
        drafts = d.quotes.count { it.status == QuoteStatus.DRAFT && inP(it.createdAt) },
        quoted = mine.sumOf { it.total },
        accepted = accepted.size,
        acceptedAmount = accepted.sumOf { it.total },
        acceptedCost = accepted.sumOf { it.cost },
        produced = orders.filter { inP(it.finishedAt) }.sumOf { it.total },
        delivered = orders.filter { inP(it.deliveredAt) }.sumOf { it.total },
        collected = orders.filter { inP(it.paidAt) }.sumOf { it.paidAmount },
        by3d = mine.sumOf { q -> q.items.filter { it.process == Process.PRINT3D }.sumOf { it.total } },
        byPlotter = mine.sumOf { q -> q.items.filter { it.process == Process.PLOTTER }.sumOf { it.total } },
        otherCurrency = issued.size - mine.size,
    )
}

fun countOrders(d: NexoraData, s: OrderStatus) = d.orders.count { it.status == s }

/** Presupuestos en CSV (para planillas). Solo datos comerciales, sin costos internos. */
fun quotesCsv(d: NexoraData, now: Long, fmtDate: (Long) -> String): String {
    fun cell(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
    val head = listOf("Número", "Fecha", "Cliente", "Tipo", "Estado", "Moneda", "Total", "Productos").joinToString(";")
    val rows = d.quotes.sortedBy { it.number }.map { q ->
        listOf(q.code, fmtDate(q.createdAt), q.clientName, q.typeLabel, q.effectiveStatus(now).label, q.currency,
            String.format(java.util.Locale.US, "%.2f", q.total),
            q.items.joinToString(" | ") { "${it.quantity} × ${it.title}" + if (it.dimensions.isNotBlank()) " (${it.dimensions})" else "" },
        ).joinToString(";") { cell(it) }
    }
    return (listOf(head) + rows).joinToString("\n")
}

fun sameAmount(a: Double, b: Double) = abs(a - b) < 0.005
