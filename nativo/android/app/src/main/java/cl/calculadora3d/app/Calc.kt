// Lógica de cálculo, igual a la calculadora web de referencia.
// costo máquina/h = depreciación + electricidad + desgaste de boquilla
// costo unidad   = horas × costo máquina/h + gramos × $/g del material
// 1 a 10 unidades: total = costo total × multiplicador (con precio mínimo por pedido)
// 11+ unidades:    rango = costo total × (1 + margen bajo) … costo total × (1 + margen alto)

package cl.calculadora3d.app

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

enum class Material { PLA, PETG, TPU }

data class Printer(val id: String, val name: String, val depreciation: Double)

val PRINTERS = listOf(
    Printer("a1mini", "Bambu Lab A1 Mini", 74.0),
    Printer("a1", "Bambu Lab A1", 97.0),
    Printer("p2s", "Bambu Lab P2S", 139.0),
    Printer("p1s", "Bambu Lab P1S", 153.0),
    Printer("custom", "Otra / personalizada", 184.0),
)

const val WHOLESALE_FROM = 11

/** Monedas de Sudamérica y México. Los separadores siguen la costumbre de cada país. */
data class Currency(
    val code: String,
    val country: String,
    val symbol: String,
    val decimals: Int,
    val thousands: Char,
    val decimal: Char,
    val plural: String, // "pesos chilenos"
    val taxIdLabel: String, // RUT, CUIT, RUC…
)

val CURRENCIES = listOf(
    Currency("CLP", "Chile", "$", 0, '.', ',', "pesos chilenos", "RUT"),
    Currency("ARS", "Argentina", "$", 2, '.', ',', "pesos argentinos", "CUIT"),
    Currency("BOB", "Bolivia", "Bs", 2, '.', ',', "bolivianos", "NIT"),
    Currency("BRL", "Brasil", "R$", 2, '.', ',', "reales", "CNPJ / CPF"),
    Currency("COP", "Colombia", "$", 0, '.', ',', "pesos colombianos", "NIT"),
    Currency("USD", "Ecuador", "$", 2, '.', ',', "dólares estadounidenses", "RUC"),
    Currency("PYG", "Paraguay", "₲", 0, '.', ',', "guaraníes", "RUC"),
    Currency("PEN", "Perú", "S/", 2, ',', '.', "soles", "RUC"),
    Currency("UYU", "Uruguay", "\$U", 2, '.', ',', "pesos uruguayos", "RUT"),
    Currency("VES", "Venezuela", "Bs.", 2, '.', ',', "bolívares", "RIF"),
    Currency("MXN", "México", "$", 2, ',', '.', "pesos mexicanos", "RFC"),
)

fun currencyOf(code: String) = CURRENCIES.firstOrNull { it.code == code } ?: CURRENCIES.first()

data class Settings(
    val pricePerGram: Map<Material, Double> = mapOf(Material.PLA to 20.0, Material.PETG to 24.0, Material.TPU to 28.0),
    val printerId: String = "custom",
    val depreciation: Double = 184.0,
    val electricity: Double = 20.0,
    val nozzleWear: Double = 20.0,
    val multiplier: Double = 5.0,
    val minOrder: Double = 10000.0,
    val wholesaleLow: Double = 70.0, // %
    val wholesaleHigh: Double = 85.0, // %
    // Tu negocio: aparece en el presupuesto
    val currency: String = "CLP",
    val businessName: String = "",
    val logo: ByteArray? = null,
    val taxId: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val validityDays: Int = 15, // 0 = sin validez
    val notes: String = "",
) {
    fun price(m: Material) = pricePerGram[m] ?: 0.0
    val cur: Currency get() = currencyOf(currency)
    /** Los valores precargados de las impresoras están en pesos chilenos. */
    val printerPresets: Boolean get() = currency == "CLP"
}

data class MixPart(val material: Material, val grams: Double)

data class Piece(
    val name: String,
    val grams: Double,
    val hours: Double,
    val qty: Int,
    val material: Material,
    /** Mezcla de materiales importada (p. ej. PLA + TPU). Se usa solo si suma los mismos gramos que [grams]. */
    val mix: List<MixPart>? = null,
) {
    /** La mezcla, solo si sigue vigente (el usuario no cambió los gramos). */
    val activeMix: List<MixPart>?
        get() {
            val m = mix ?: return null
            if (m.size <= 1) return null
            return if (abs(m.sumOf { it.grams } - grams) < 0.05) m else null
        }
}

/** Costo del material por unidad, respetando una mezcla importada si sigue vigente. */
fun materialCost(p: Piece, s: Settings): Double =
    p.activeMix?.sumOf { it.grams * s.price(it.material) } ?: (p.grams * s.price(p.material))

data class CalcResult(
    val wholesale: Boolean,
    val machineRate: Double,
    val machineUnit: Double,
    val materialUnit: Double,
    val unitCost: Double,
    val totalCost: Double,
    // minorista
    val total: Double = 0.0,
    val unitPrice: Double = 0.0,
    val minApplied: Boolean = false,
    val rawTotal: Double = 0.0,
    val profit: Double = 0.0,
    // mayorista
    val low: Double = 0.0,
    val high: Double = 0.0,
    val unitLow: Double = 0.0,
    val unitHigh: Double = 0.0,
)

/** Redondeo igual a Math.round de JavaScript (0,5 hacia arriba). */
fun jsRound(x: Double): Double = floor(x + 0.5)

/** Redondea un monto a los decimales de la moneda (la mitad se aleja del cero: 2,675 → 2,68). */
fun roundMoney(x: Double, decimals: Int): Double {
    val f = Math.pow(10.0, decimals.toDouble())
    val r = jsRound(abs(x) * f + 1e-9) / f
    return if (x < 0) -r else r
}

fun calculate(p: Piece, s: Settings): CalcResult? {
    if (!(p.grams > 0) || !(p.hours > 0)) return null
    val qty = max(1, p.qty)
    val r = { x: Double -> roundMoney(x, s.cur.decimals) }
    val machineRate = s.depreciation + s.electricity + s.nozzleWear
    val machineUnit = p.hours * machineRate
    val materialUnit = materialCost(p, s)
    val unitCost = machineUnit + materialUnit
    val totalCost = unitCost * qty
    val base = CalcResult(false, machineRate, machineUnit, materialUnit, unitCost, totalCost)

    if (qty >= WHOLESALE_FROM) {
        val lo = 1 + s.wholesaleLow / 100
        val hi = 1 + s.wholesaleHigh / 100
        return base.copy(
            wholesale = true,
            low = r(totalCost * lo),
            high = r(totalCost * hi),
            unitLow = r(unitCost * lo),
            unitHigh = r(unitCost * hi),
        )
    }

    val rawTotal = r(totalCost * s.multiplier)
    val minApplied = s.minOrder > 0 && rawTotal < s.minOrder
    val total = if (minApplied) s.minOrder else rawTotal
    return base.copy(
        rawTotal = rawTotal,
        minApplied = minApplied,
        total = total,
        unitPrice = r(total / qty),
        profit = r(total - r(totalCost)),
    )
}

/** Monto con el formato de la moneda: $1.234.567 · R$ 1.234,50 · S/ 1,234.50 */
fun money(n: Double, c: Currency): String {
    val r = roundMoney(n, c.decimals)
    val neg = r < 0
    val cents = Math.round(abs(r) * Math.pow(10.0, c.decimals.toDouble()))
    val f = Math.pow(10.0, c.decimals.toDouble()).toLong()
    val whole = (cents / f).toString().reversed().chunked(3).joinToString(c.thousands.toString()).reversed()
    val dec = if (c.decimals > 0) c.decimal + (cents % f).toString().padStart(c.decimals, '0') else ""
    val sep = if (c.symbol == "$") "" else " "
    return (if (neg) "-" else "") + c.symbol + sep + whole + dec
}

/** Formato peso chileno: $1.234.567 */
fun clp(n: Double): String = money(n, CURRENCIES.first())

/** Número con coma decimal: 3,5 */
fun num(n: Double): String {
    if (!n.isFinite()) return ""
    val r = jsRound(n * 100) / 100
    if (r == floor(r)) return r.toLong().toString()
    return String.format(java.util.Locale.US, "%.2f", r).trimEnd('0').replace('.', ',')
}

/** Acepta "3,5" o "3.5" (y "1.000" como mil cuando hay 3 decimales tras un punto). */
fun parseNum(text: String): Double {
    val t = text.trim()
    if (t.isEmpty()) return Double.NaN
    val normalized = if (Regex("""^\d{1,3}(\.\d{3})+$""").matches(t)) t.replace(".", "") else t.replace(',', '.')
    return normalized.toDoubleOrNull() ?: Double.NaN
}
