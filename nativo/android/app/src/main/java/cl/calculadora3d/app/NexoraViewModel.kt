// Estado de NEXORA: datos locales (clientes, presupuestos, inventario, órdenes) y navegación interna.

package cl.calculadora3d.app

import android.app.Application
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

/** Pantallas que se abren encima de una sección (con Atrás vuelven). */
sealed interface Route {
    data object Clients : Route
    data class ClientView(val id: String) : Route
    /** [forQuote] = al guardar, el cliente se asigna a ese presupuesto. */
    data class ClientEdit(val id: String?, val forQuote: String? = null) : Route
    data class ClientPick(val quoteId: String) : Route
    data object Orders : Route
    data class OrderView(val id: String) : Route
    data object Reports : Route
    data object Costs : Route
    data object Business : Route
    data object Backup : Route
    data class QuoteView(val id: String) : Route
    data class StockView(val id: String) : Route
    data class StockEdit(val id: String?, val kind: StockKind) : Route
}

/** Pregunta de confirmación pendiente (operaciones destructivas o stock negativo). */
data class Confirm(val title: String, val lines: List<String>, val yes: String, val danger: Boolean = true, val onYes: () -> Unit)

class NexoraViewModel(app: Application) : AndroidViewModel(app) {
    val store = NexoraStore(app)
    private val ids: () -> String = { UUID.randomUUID().toString() }
    fun now() = System.currentTimeMillis()

    var data by mutableStateOf(NexoraData())
        private set
    /** Aviso breve (abajo de la pantalla). */
    var toast by mutableStateOf<String?>(null)
    var confirm by mutableStateOf<Confirm?>(null)

    init {
        val r = store.load(now(), ids)
        data = r.data
        toast = r.notice
        viewModelScope.launch(Dispatchers.IO) { runCatching { store.autoBackup(r.data, now()) } }
    }

    /** Aplica una operación: guarda si salió bien, muestra el error si no. Devuelve si se aplicó. */
    fun run(op: Op, success: String? = null): Boolean {
        if (op.error != null) { toast = op.error; return false }
        if (op.needsConfirm.isNotEmpty()) return false
        if (op.data !== data) {
            data = op.data
            store.save(op.data)
        }
        if (success != null) toast = success
        return true
    }

    /** Operación que puede pedir confirmar stock negativo: pregunta y la repite con permiso. */
    fun runConfirming(title: String, success: String?, attempt: (allowNegative: Boolean) -> Op, after: () -> Unit = {}) {
        val op = attempt(false)
        if (op.needsConfirm.isNotEmpty()) {
            confirm = Confirm(title, op.needsConfirm + "¿Continuar de todos modos?", "Continuar") {
                if (run(attempt(true), success)) after()
            }
        } else if (run(op, success)) after()
    }

    fun replaceAll(d: NexoraData) {
        data = d
        store.save(d)
    }

    fun newId() = ids()

    // ---------- Navegación ----------

    val stack = mutableStateListOf<Route>()
    fun push(r: Route) { stack.add(r) }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    fun clearStack() { stack.clear() }
    fun replace(r: Route) { pop(); push(r) }

    // ---------- Presupuestos ----------

    private fun logo(s: Settings) = s.logo?.let { Base64.encodeToString(it, Base64.NO_WRAP) }

    fun addItem(item: QuoteItem, s: Settings): Boolean {
        val before = data.activeDraft
        val ok = run(addItemToDraft(data, s, item, logo(s), now(), ids))
        if (ok) toast = "Agregado a ${data.activeDraft?.code ?: "el presupuesto"}" + if (before == null) " (presupuesto nuevo)" else ""
        return ok
    }

    fun setStatus(id: String, st: QuoteStatus, s: Settings) = run(setQuoteStatus(data, id, st, s, logo(s), now()), "Estado: ${st.label}")

    fun duplicate(id: String, s: Settings) {
        val (op, newId) = duplicateQuote(data, id, s, logo(s), now(), ids)
        if (run(op, "Copia creada como borrador") && newId != null) replace(Route.QuoteView(newId))
    }

    fun newEmptyDraft(s: Settings) {
        val (d, q) = newDraft(data, s, logo(s), now(), ids)
        replaceAll(d)
        push(Route.QuoteView(q.id))
    }

    fun toOrder(quoteId: String, due: Long?) {
        val (op, orderId) = createOrder(data, quoteId, due, now(), ids)
        if (run(op, "Orden de trabajo creada") && orderId != null) push(Route.OrderView(orderId))
    }

    fun ordersStatus(orderId: String, st: OrderStatus, plan: List<PlanLine> = emptyList(), returnStock: Boolean = false) =
        runConfirming("Stock insuficiente", "Orden: ${st.label}", { neg ->
            setOrderStatus(data, orderId, st, now(), ids, plan, neg, returnStock)
        })

    // ---------- Inventario ----------

    fun movement(itemId: String, type: MovementType, amount: Double, increase: Boolean, reason: String, done: () -> Unit) =
        runConfirming("Stock negativo", "Movimiento registrado", { neg ->
            addMovement(data, itemId, type, amount, increase, reason, now(), ids, neg)
        }, done)

    fun reverse(movementId: String) = runConfirming("Stock negativo", "Movimiento revertido", { neg ->
        reverseMovement(data, movementId, "", now(), ids, neg)
    })

    fun setCountry(code: String) = run(Op(data.copy(businessCountry = code)))

    // ---------- Ítems desde los motores (copias para el presupuesto) ----------

    /** Ítem de impresión 3D con el precio que verá el cliente (incluye el precio final mayorista). */
    fun item3d(vm: CalculatorViewModel): QuoteItem? {
        val r = vm.result ?: return null
        val (total, unit) = vm.quote ?: return null
        val p = vm.piece
        val mix = p.activeMix
        val uses = (mix ?: listOf(MixPart(p.material, p.grams))).map {
            MaterialUse(StockKind.FILAMENT, it.material.name, "${it.material.name} · ${num(it.grams)} g por unidad", it.grams * p.qty)
        }
        return QuoteItem(ids(), Process.PRINT3D, p.name.ifBlank { "Pieza impresa en 3D" }, "",
            mix?.joinToString(" + ") { it.material.name } ?: p.material.name, "", p.qty, unit, total, r.totalCost, uses)
    }

    /** Ítem de plotter: cada diseño (material, color, medidas) con su consumo de rollo. */
    fun itemPlotter(pvm: PlotterViewModel, decimals: Int): QuoteItem? {
        val r = (pvm.outcome(decimals) as? PlotterOutcome.Ok)?.r ?: return null
        val j = pvm.job
        val uses = r.lines.map { l ->
            val m = l.material
            val lengthCm = l.layout?.lengthCm ?: (if (m.widthCm > 0) l.theoreticalAreaCm2 / m.widthCm * (1 + j.wastePct / 100) else 0.0)
            MaterialUse(StockKind.PLOTTER, m.categoryId, "${m.name}${l.line.color.ifBlank { m.color }.let { if (it.isBlank()) "" else ", $it" }} · ${num(lengthCm)} cm de largo",
                lengthCm, stockId = m.id.takeIf { data.stockItem(it) != null })
        }
        fun label(l: PlotterLineResult) = l.line.color.ifBlank { l.material.color }.let { if (it.isBlank()) l.material.name else "${l.material.name}, $it" }
        return QuoteItem(ids(), Process.PLOTTER, j.name.ifBlank { "Corte en plotter" }, j.description,
            r.lines.joinToString(" / ") { label(it) },
            r.lines.joinToString(" / ") { "${num(it.line.widthCm)} × ${num(it.line.heightCm)} cm" + if (it.line.piecesPerUnit > 1) " × ${it.line.piecesPerUnit}" else "" },
            j.quantity, r.unitPrice, r.price, r.totalCost, uses)
    }
}
