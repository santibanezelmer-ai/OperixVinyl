// Modelo de datos local de NEXORA: clientes, presupuestos, inventario y órdenes de trabajo.
// Todo vive en el teléfono (ver nativo/docs/arquitectura-nexora.md). Los ids son UUID para poder sincronizar a futuro.

package cl.calculadora3d.app

const val NEXORA_SCHEMA = 1

enum class ClientKind(val label: String) { PERSON("Persona"), COMPANY("Empresa") }

data class Client(
    val id: String,
    val name: String,
    val kind: ClientKind = ClientKind.PERSON,
    val taxId: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val city: String = "",
    val country: String = "",
    val notes: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

// ---------- Presupuestos ----------

enum class QuoteStatus(val label: String) {
    DRAFT("Borrador"), SENT("Enviado"), ACCEPTED("Aceptado"), REJECTED("Rechazado"), EXPIRED("Vencido")
}

/** Unidad de inventario: filamento en gramos, plotter en centímetros de largo de rollo. */
enum class StockKind(val label: String, val unit: String) { FILAMENT("Impresión 3D", "g"), PLOTTER("Plotter", "cm") }

/** Material que necesita un ítem. [stockId] null = se elige el carrete o rollo al pasar a producción. */
data class MaterialUse(
    val kind: StockKind,
    val category: String,
    val label: String,
    val quantity: Double,
    val stockId: String? = null,
)

/** Producto o servicio del presupuesto, calculado por uno de los motores. Es una copia: no cambia después. */
data class QuoteItem(
    val id: String,
    val process: Process,
    val title: String,
    val description: String = "",
    val material: String = "",
    val dimensions: String = "",
    val quantity: Int = 1,
    val unitPrice: Double,
    val total: Double,
    /** Costo interno estimado (no se muestra al cliente). */
    val cost: Double = 0.0,
    val uses: List<MaterialUse> = emptyList(),
)

/** Datos del negocio copiados al emitir el presupuesto. */
data class BusinessSnapshot(
    val name: String = "",
    val country: String = "",
    val taxLabel: String = "",
    val taxId: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val validityDays: Int = 15,
    val terms: String = "",
    /** Clave del logo en [NexoraData.logos]; así el logo no se repite en cada presupuesto. */
    val logoRef: String? = null,
)

data class QuoteRecord(
    val id: String,
    val number: Int,
    val createdAt: Long,
    val updatedAt: Long,
    /** Fecha en que dejó de ser borrador; la validez se cuenta desde aquí. */
    val issuedAt: Long? = null,
    val clientId: String? = null,
    val clientName: String = "",
    val items: List<QuoteItem> = emptyList(),
    val currency: String,
    val business: BusinessSnapshot = BusinessSnapshot(),
    /** Observaciones que ve el cliente. */
    val notes: String = "",
    val status: QuoteStatus = QuoteStatus.DRAFT,
    val statusAt: Long = createdAt,
    val orderId: String? = null,
) {
    val total: Double get() = items.sumOf { it.total }
    val cost: Double get() = items.sumOf { it.cost }
    val code: String get() = "P-" + number.toString().padStart(4, '0')
    val processes: Set<Process> get() = items.map { it.process }.toSet()
    val typeLabel: String
        get() = when (processes.size) { 0 -> "Sin productos"; 1 -> processes.first().label; else -> "Mixto (3D + plotter)" }

    /** Vence a medianoche del último día de validez. null = sin plazo o borrador. */
    val validUntil: Long?
        get() {
            val from = issuedAt ?: return null
            if (business.validityDays <= 0) return null
            return from + business.validityDays * DAY_MS
        }

    /** Estado mostrado: un presupuesto enviado y vencido aparece como Vencido. */
    fun effectiveStatus(now: Long): QuoteStatus {
        val until = validUntil
        return if (status == QuoteStatus.SENT && until != null && now > until) QuoteStatus.EXPIRED else status
    }
}

const val DAY_MS = 86_400_000L

// ---------- Inventario ----------

data class StockItem(
    val id: String,
    val kind: StockKind,
    /** PLA, PETG, TPU u otro (filamento); id de categoría del plotter (vinilo, pvc…). */
    val category: String,
    val name: String,
    val brand: String = "",
    val color: String = "",
    /** Peso inicial (g) o largo inicial (cm). */
    val initial: Double,
    /** Ancho del rollo (solo plotter). */
    val widthCm: Double = 0.0,
    val price: Double,
    val purchaseDate: String = "",
    /** Aviso de stock bajo, en la unidad del material. 0 = sin aviso. */
    val lowStock: Double = 0.0,
    val archived: Boolean = false,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
) {
    val unit: String get() = kind.unit
    /** $/g o $/cm de largo. */
    val costPerUnit: Double get() = if (initial > 0) price / initial else 0.0
    val costPerCm2: Double get() = if (initial > 0 && widthCm > 0) price / (initial * widthCm) else 0.0
    val costPerMeter: Double get() = costPerUnit * 100
}

enum class MovementType(val label: String, val sign: Int) {
    PURCHASE("Compra", 1), CONSUMPTION("Consumo", -1), ADJUSTMENT("Ajuste", 0), LOSS("Pérdida", -1),
    RETURN("Devolución", 1), REVERSAL("Reversa", 0)
}

/** [quantity] lleva el signo real (+ entra, − sale). Una reversa apunta al movimiento que anula. */
data class StockMovement(
    val id: String,
    val itemId: String,
    val type: MovementType,
    val quantity: Double,
    val date: Long,
    val reason: String = "",
    val orderId: String? = null,
    val reversesId: String? = null,
    val reversedById: String? = null,
)

// ---------- Órdenes de trabajo ----------

enum class OrderStatus(val label: String) {
    PENDING("Pendiente"), IN_PRODUCTION("En producción"), PAUSED("En pausa"), DONE("Terminado"),
    DELIVERED("Entregado"), CANCELLED("Cancelado")
}

data class ProgressNote(val at: Long, val text: String)

data class WorkOrder(
    val id: String,
    val number: Int,
    val quoteId: String,
    val quoteNumber: Int,
    val clientId: String?,
    val clientName: String,
    val items: List<QuoteItem>,
    val currency: String,
    val status: OrderStatus = OrderStatus.PENDING,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val startDate: Long? = null,
    val dueDate: Long? = null,
    val finishedAt: Long? = null,
    val deliveredAt: Long? = null,
    val notes: String = "",
    val progress: List<ProgressNote> = emptyList(),
    /** Ya se descontaron los materiales (evita consumir dos veces). */
    val stockApplied: Boolean = false,
    /** Cobro: independiente de terminado y entregado. */
    val paidAmount: Double = 0.0,
    val paidAt: Long? = null,
) {
    val total: Double get() = items.sumOf { it.total }
    val cost: Double get() = items.sumOf { it.cost }
    val code: String get() = "OT-" + number.toString().padStart(4, '0')
    val typeLabel: String
        get() = items.map { it.process }.toSet().let { if (it.size == 1) it.first().label else "Mixto (3D + plotter)" }
    val fullyPaid: Boolean get() = total > 0 && paidAmount >= total - 0.005
}

// ---------- Documento completo ----------

data class NexoraData(
    val schema: Int = NEXORA_SCHEMA,
    val clients: List<Client> = emptyList(),
    val quotes: List<QuoteRecord> = emptyList(),
    val stock: List<StockItem> = emptyList(),
    val movements: List<StockMovement> = emptyList(),
    val orders: List<WorkOrder> = emptyList(),
    val quoteSeq: Int = 0,
    val orderSeq: Int = 0,
    /** País del negocio (código ISO), separado de la moneda de cotización. */
    val businessCountry: String = "CL",
    /** Presupuesto en preparación al que "Agregar al presupuesto" suma ítems. */
    val activeDraftId: String? = null,
    val logos: Map<String, String> = emptyMap(),
) {
    fun client(id: String?) = clients.firstOrNull { it.id == id }
    fun quote(id: String?) = quotes.firstOrNull { it.id == id }
    fun order(id: String?) = orders.firstOrNull { it.id == id }
    fun stockItem(id: String?) = stock.firstOrNull { it.id == id }
    fun available(itemId: String): Double = movements.filter { it.itemId == itemId }.sumOf { it.quantity }
    fun movementsOf(itemId: String) = movements.filter { it.itemId == itemId }.sortedByDescending { it.date }
    val activeDraft: QuoteRecord? get() = quote(activeDraftId)?.takeIf { it.status == QuoteStatus.DRAFT }
}
