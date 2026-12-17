// Motor de cotización de plotter de corte. Independiente del motor de impresión 3D (Calc.kt):
// solo comparte la moneda y el redondeo de dinero.
//
// Fórmulas verificadas en "Cotizador de Vinil.xlsx" (ver nativo/docs/plan-plotter.md):
//   costo cm² = precio rollo ÷ (ancho × largo)          material = ancho × alto × costo cm²
//   material + corte = material × factor total (×3 vinil, ×2 PVC / cartulina)
//   base = material + corte + gastos fijos (mano de obra + luz + plancha + otros, por trabajo)
//   ganancia = base × 50 %        total = base + ganancia + camisa (adicional sin margen)
// Lo nuevo (no está en el Excel): cantidad, cálculo por rollo, desperdicio, máquina y tiempo.

package cl.calculadora3d.app

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// ---------- Catálogos ----------

/** Categoría de material con su factor total (material + cargo de corte). Factor 3 = material ×1 + corte ×2. */
data class PlotterCategory(val id: String, val name: String, val factor: Double)

/** Material en rollo u hoja. Todas las medidas en centímetros; el precio en la moneda del negocio. */
data class PlotterMaterial(
    val id: String,
    val name: String,
    val categoryId: String,
    val brand: String = "",
    val color: String = "",
    val widthCm: Double,
    val lengthCm: Double,
    val price: Double,
    val supplier: String = "",
    val purchaseDate: String = "",
    val notes: String = "",
) {
    val areaCm2: Double get() = widthCm * lengthCm
    val pricePerCm2: Double get() = if (areaCm2 > 0) price / areaCm2 else 0.0
    /** Precio por metro lineal de rollo (ancho completo). */
    val pricePerMeter: Double get() = if (lengthCm > 0) price / lengthCm * 100 else 0.0
    fun costFor(areaCm2: Double) = areaCm2 * pricePerCm2
}

/** Plotter de corte. Las capacidades que no se conocen quedan en null (no se inventan). */
data class PlotterMachine(
    val id: String,
    val name: String,
    /** Ancho máximo de material que acepta. */
    val maxMediaWidthCm: Double? = null,
    /** Ancho útil de corte. */
    val cutWidthCm: Double? = null,
    /** Largo máximo de corte con material en rollo / con respaldo. */
    val maxCutLengthCm: Double? = null,
    /** Costo por hora de uso (depreciación, luz de la máquina…). 0 = no se cobra por tiempo. */
    val hourlyCost: Double = 0.0,
    val notes: String = "",
)

/** Ajustes del plotter: gastos por trabajo, mano de obra, márgenes y disposición en rollo. */
data class PlotterSettings(
    val categories: List<PlotterCategory> = DEFAULT_PLOTTER_CATEGORIES,
    val materials: List<PlotterMaterial> = emptyList(),
    val machines: List<PlotterMachine> = DEFAULT_PLOTTERS,
    // Gastos de operación por trabajo (Excel: Luz 20, Plancha 0, Otros 0)
    val electricityPerJob: Double = 20.0,
    val pressPerJob: Double = 0.0,
    val otherPerJob: Double = 0.0,
    // Mano de obra (Excel: M. Obra 50 por trabajo)
    val laborPerJob: Double = 50.0,
    val laborPerHour: Double = 0.0,
    // Márgenes
    val marginPct: Double = 50.0,
    val minOrder: Double = 0.0,
    // Disposición en rollo
    val spacingCm: Double = 0.5,
    val rollMarginCm: Double = 1.0,
    val defaultWastePct: Double = 0.0,
) {
    fun category(id: String?) = categories.firstOrNull { it.id == id }
    fun material(id: String?) = materials.firstOrNull { it.id == id }
    fun machine(id: String?) = machines.firstOrNull { it.id == id }
}

val DEFAULT_PLOTTER_CATEGORIES = listOf(
    PlotterCategory("vinilo", "Vinilo adhesivo", 3.0),
    PlotterCategory("vinilo-textil", "Vinilo textil", 3.0),
    PlotterCategory("pvc", "PVC", 2.0),
    PlotterCategory("cartulina", "Cartulina", 2.0),
    PlotterCategory("cinta", "Cinta de transferencia", 1.0),
    PlotterCategory("otro", "Otro", 2.0),
)

/** Medidas tomadas de las fichas técnicas oficiales de Silhouette America (dic. 2026). */
val DEFAULT_PLOTTERS = listOf(
    PlotterMachine("cameo5", "Silhouette Cameo 5", maxMediaWidthCm = 30.5, cutWidthCm = 29.5, maxCutLengthCm = 487.7,
        notes = "Ficha oficial: área de corte 29,5 cm × 487,7 cm con material con respaldo; material de 5 a 12 in."),
    PlotterMachine("cameo5plus", "Silhouette Cameo 5 Plus", maxMediaWidthCm = 38.1, cutWidthCm = 37.1, maxCutLengthCm = 487.7,
        notes = "Ficha oficial: área de corte 37,1 cm × 487,7 cm con material con respaldo; material hasta 15 in."),
    PlotterMachine("cameo4", "Silhouette Cameo 4",
        notes = "Medidas no verificadas: complétalas con el manual de tu máquina."),
)

// ---------- Trabajo ----------

enum class PlotterMethod { SURFACE, ROLL }

/** Un diseño (una capa / un color) dentro del producto. Pensado para varias líneas por cotización. */
data class PlotterLine(
    val materialId: String?,
    val color: String = "",
    val widthCm: Double,
    val heightCm: Double,
    /** Piezas de este diseño por cada unidad del producto. */
    val piecesPerUnit: Int = 1,
)

data class Extra(val name: String, val amount: Double)

data class PlotterJob(
    val name: String = "",
    val description: String = "",
    val machineId: String? = null,
    val lines: List<PlotterLine>,
    /** Unidades del producto (p. ej. 20 poleras). */
    val quantity: Int = 1,
    val method: PlotterMethod = PlotterMethod.SURFACE,
    /** Desperdicio adicional (fallas, pruebas, depilado), % sobre el material teórico. */
    val wastePct: Double = 0.0,
    /** Mano de obra del trabajo; null = la de los ajustes. */
    val labor: Double? = null,
    val extras: List<Extra> = emptyList(),
    val hours: Double = 0.0,
    val notes: String = "",
)

// ---------- Resultado ----------

/** Cómo se acomodan las piezas en el rollo. */
data class RollLayout(
    val usableWidthCm: Double,
    val perRow: Int,
    val rows: Int,
    val rotated: Boolean,
    val lengthCm: Double,
    val consumedAreaCm2: Double,
)

data class PlotterLineResult(
    val line: PlotterLine,
    val material: PlotterMaterial,
    val factor: Double,
    val pieces: Int,
    val theoreticalAreaCm2: Double,
    val layout: RollLayout?,
    val materialTheoretical: Double,
    /** Sobrante del rollo por la forma de acomodar (solo método rollo). */
    val geometricWaste: Double,
    /** Desperdicio adicional configurable. */
    val extraWaste: Double,
    val cutCharge: Double,
) {
    val materialTotal: Double get() = materialTheoretical + geometricWaste + extraWaste
}

data class PlotterResult(
    val lines: List<PlotterLineResult>,
    val materialTheoretical: Double,
    val geometricWaste: Double,
    val extraWaste: Double,
    val cutCharge: Double,
    val extras: Double,
    val labor: Double,
    val operation: Double,
    /** Costo real: material (con desperdicios) + adicionales + mano de obra + operación. */
    val totalCost: Double,
    val profit: Double,
    val rawPrice: Double,
    val price: Double,
    val unitPrice: Double,
    val minApplied: Boolean,
    val warnings: List<String>,
) {
    val materialTotal: Double get() = materialTheoretical + geometricWaste + extraWaste
    /** Lo que queda después de pagar todos los costos reales (incluye cargo de corte y margen). */
    val earnings: Double get() = price - totalCost
}

sealed class PlotterError(message: String) : Exception(message) {
    class MissingMaterial : PlotterError("Elige un material.")
    class InvalidSize : PlotterError("Ingresa el ancho y el alto del diseño.")
    class DoesNotFit(val usable: Double) : PlotterError("El diseño no cabe en el ancho útil del rollo (${num(usable)} cm).")
}

/**
 * Acomoda [pieces] diseños de [w]×[h] cm en un rollo de [rollWidth] cm. Prueba el diseño normal y girado
 * y elige el que consume menos largo. Devuelve null si no cabe de ninguna forma.
 */
fun layoutOnRoll(w: Double, h: Double, pieces: Int, rollWidth: Double, cutWidth: Double?, spacing: Double, margin: Double): RollLayout? {
    val usable = min(rollWidth, cutWidth ?: rollWidth) - 2 * margin
    fun fit(pw: Double, ph: Double, rotated: Boolean): RollLayout? {
        if (pw <= 0 || ph <= 0 || pw > usable + 1e-9) return null
        val perRow = max(1, floor((usable + spacing + 1e-9) / (pw + spacing)).toInt())
        val rows = ceil(pieces.toDouble() / perRow).toInt()
        val length = rows * ph + (rows - 1) * spacing + 2 * margin
        return RollLayout(usable, perRow, rows, rotated, length, length * rollWidth)
    }
    val normal = fit(w, h, false)
    val turned = if (w != h) fit(h, w, true) else null
    return listOfNotNull(normal, turned).minByOrNull { it.lengthCm }
}

fun plotterCalculate(job: PlotterJob, s: PlotterSettings, decimals: Int): PlotterResult {
    val r = { x: Double -> roundMoney(x, decimals) }
    val qty = max(1, job.quantity)
    val machine = s.machine(job.machineId)
    val warnings = mutableListOf<String>()

    val lines = job.lines.map { line ->
        val mat = s.material(line.materialId) ?: throw PlotterError.MissingMaterial()
        if (!(line.widthCm > 0) || !(line.heightCm > 0)) throw PlotterError.InvalidSize()
        val factor = s.category(mat.categoryId)?.factor ?: 1.0
        val pieces = qty * max(1, line.piecesPerUnit)
        val theoArea = line.widthCm * line.heightCm * pieces
        val theoCost = mat.costFor(theoArea)
        var layout: RollLayout? = null
        var geometric = 0.0
        if (job.method == PlotterMethod.ROLL) {
            layout = layoutOnRoll(line.widthCm, line.heightCm, pieces, mat.widthCm, machine?.cutWidthCm, s.spacingCm, s.rollMarginCm)
                ?: throw PlotterError.DoesNotFit(min(mat.widthCm, machine?.cutWidthCm ?: mat.widthCm) - 2 * s.rollMarginCm)
            geometric = max(0.0, mat.costFor(layout.consumedAreaCm2) - theoCost)
            if (layout.lengthCm > mat.lengthCm) warnings += "${mat.name}: se necesitan ${num(r1(layout.lengthCm))} cm y el rollo tiene ${num(mat.lengthCm)} cm."
            machine?.maxCutLengthCm?.let { if (layout.lengthCm > it) warnings += "${machine.name} corta hasta ${num(it)} cm de largo: divide el trabajo." }
        }
        if (machine?.maxMediaWidthCm != null && mat.widthCm > machine.maxMediaWidthCm + 1e-9)
            warnings += "${mat.name} (${num(mat.widthCm)} cm) es más ancho que lo que acepta ${machine.name} (${num(machine.maxMediaWidthCm)} cm)."
        val extraWaste = theoCost * job.wastePct / 100
        val matTotal = theoCost + geometric + extraWaste
        PlotterLineResult(line, mat, factor, pieces, theoArea, layout, theoCost, geometric, extraWaste, matTotal * (factor - 1))
    }
    if (lines.isEmpty()) throw PlotterError.MissingMaterial()

    val materialTheoretical = lines.sumOf { it.materialTheoretical }
    val geometric = lines.sumOf { it.geometricWaste }
    val extraWaste = lines.sumOf { it.extraWaste }
    val materialTotal = materialTheoretical + geometric + extraWaste
    val cutCharge = lines.sumOf { it.cutCharge }
    val extras = job.extras.sumOf { it.amount }
    val labor = (job.labor ?: s.laborPerJob) + s.laborPerHour * job.hours
    val operation = s.electricityPerJob + s.pressPerJob + s.otherPerJob + (machine?.hourlyCost ?: 0.0) * job.hours
    val totalCost = materialTotal + extras + labor + operation
    val base = materialTotal + cutCharge + labor + operation
    val profit = base * s.marginPct / 100
    val rawPrice = r(base + profit + extras) // adicionales sin margen (como la "Camisa" del Excel)
    val minApplied = s.minOrder > 0 && rawPrice < s.minOrder
    val price = if (minApplied) s.minOrder else rawPrice
    return PlotterResult(lines, materialTheoretical, geometric, extraWaste, cutCharge, extras, labor, operation,
        totalCost, profit, rawPrice, price, r(price / qty), minApplied, warnings)
}

private fun r1(x: Double) = Math.round(x * 10) / 10.0
