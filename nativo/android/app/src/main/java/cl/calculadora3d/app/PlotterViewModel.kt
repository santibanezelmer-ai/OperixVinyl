// Estado del cotizador de plotter: trabajo en curso (no se guarda) y catálogos/ajustes (se guardan).

package cl.calculadora3d.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import java.util.UUID

/** Fila editable de "materiales adicionales". */
/** Un diseño del trabajo: su material, color, medidas y piezas por unidad (varios colores o materiales por trabajo). */
class DesignRow(materialId: String? = null, color: String = "") {
    var materialId by mutableStateOf(materialId)
    var color by mutableStateOf(color)
    var width by mutableStateOf("")
    var height by mutableStateOf("")
    var pieces by mutableStateOf("1")
    /** Lista de materiales desplegada para elegir. */
    var picking by mutableStateOf(false)
}

class ExtraRow(name: String = "", amount: String = "") {
    var name by mutableStateOf(name)
    var amount by mutableStateOf(amount)
}

/** Resultado del cálculo o el motivo por el que no se pudo calcular. */
sealed class PlotterOutcome {
    data class Ok(val r: PlotterResult) : PlotterOutcome()
    data class Error(val message: String) : PlotterOutcome()
}

fun newId(): String = UUID.randomUUID().toString()

private fun Double?.field() = this?.let { num(it) } ?: ""
private fun String.numOrNull(): Double? = parseNum(this).takeIf { it.isFinite() }

/** Borrador editable de un material (crear o editar). */
class MaterialDraft(m: PlotterMaterial?, defaultCategory: String) {
    val id: String? = m?.id
    var name by mutableStateOf(m?.name ?: "")
    var categoryId by mutableStateOf(m?.categoryId ?: defaultCategory)
    var brand by mutableStateOf(m?.brand ?: "")
    var color by mutableStateOf(m?.color ?: "")
    var width by mutableStateOf(m?.widthCm.field())
    var length by mutableStateOf(m?.lengthCm.field())
    var price by mutableStateOf(m?.price.field())
    var supplier by mutableStateOf(m?.supplier ?: "")
    var purchaseDate by mutableStateOf(m?.purchaseDate ?: "")
    var notes by mutableStateOf(m?.notes ?: "")

    /** Material para vista previa y guardado; null si falta un dato obligatorio. */
    fun build(): PlotterMaterial? {
        val w = width.numOrNull() ?: return null
        val l = length.numOrNull() ?: return null
        val p = price.numOrNull() ?: return null
        if (name.isBlank() || w <= 0 || l <= 0 || p < 0) return null
        return PlotterMaterial(id ?: newId(), name.trim(), categoryId, brand.trim(), color.trim(), w, l, p,
            supplier.trim(), purchaseDate.trim(), notes.trim())
    }
}

/** Borrador editable de un plotter. Los campos vacíos quedan como "no informado". */
class MachineDraft(m: PlotterMachine?) {
    val id: String? = m?.id
    var name by mutableStateOf(m?.name ?: "")
    var mediaWidth by mutableStateOf(m?.maxMediaWidthCm.field())
    var cutWidth by mutableStateOf(m?.cutWidthCm.field())
    var maxLength by mutableStateOf(m?.maxCutLengthCm.field())
    var hourly by mutableStateOf(if (m == null || m.hourlyCost == 0.0) "" else num(m.hourlyCost))
    var notes by mutableStateOf(m?.notes ?: "")

    fun build(): PlotterMachine? {
        if (name.isBlank()) return null
        val positive = { t: String -> t.numOrNull()?.takeIf { it > 0 } }
        return PlotterMachine(id ?: newId(), name.trim(), positive(mediaWidth), positive(cutWidth), positive(maxLength),
            hourly.numOrNull()?.coerceAtLeast(0.0) ?: 0.0, notes.trim())
    }
}

class PlotterViewModel(app: Application) : AndroidViewModel(app) {
    // Catálogos y ajustes (se guardan)
    var ps by mutableStateOf(loadPlotter(app))
        private set

    fun update(f: (PlotterSettings) -> PlotterSettings) {
        ps = f(ps)
        savePlotter(getApplication(), ps)
    }

    /** Vuelve a leer el catálogo guardado (después de restaurar un respaldo). */
    fun reload() {
        ps = loadPlotter(getApplication())
        clearJob()
    }

    // Trabajo en curso (no se guarda)
    var name by mutableStateOf("")
    var description by mutableStateOf("")
    var machineId by mutableStateOf<String?>(ps.machines.firstOrNull()?.id)
    /** Diseños del trabajo (al menos uno). */
    val designs = mutableStateListOf(DesignRow(ps.materials.firstOrNull()?.id, ps.materials.firstOrNull()?.color ?: ""))
    var qty by mutableStateOf("1")
    var method by mutableStateOf(PlotterMethod.SURFACE)
    var waste by mutableStateOf(num(ps.defaultWastePct))
    /** Vacío = la mano de obra por trabajo de los ajustes. */
    var labor by mutableStateOf("")
    val extras = mutableStateListOf<ExtraRow>()
    var hours by mutableStateOf("")
    var notes by mutableStateOf("")

    fun selectMaterial(row: DesignRow, id: String) {
        row.materialId = id
        row.color = ps.material(id)?.color ?: ""
        row.picking = false
    }

    /** Diseño nuevo con el mismo material del último (lo usual: otro color o tamaño). */
    fun addDesign() {
        val last = designs.lastOrNull()
        designs.add(DesignRow(last?.materialId ?: ps.materials.firstOrNull()?.id, ""))
    }

    /** Deja el formulario listo para el siguiente trabajo (conserva máquina y método). */
    fun clearJob() {
        name = ""; description = ""; qty = "1"; labor = ""; hours = ""; notes = ""
        extras.clear()
        designs.clear()
        designs.add(DesignRow(ps.materials.firstOrNull()?.id, ps.materials.firstOrNull()?.color ?: ""))
        waste = num(ps.defaultWastePct)
    }

    private fun parsed(t: String): Double = parseNum(t).let { if (it.isFinite()) it else 0.0 }

    val quantity: Int get() = parseNum(qty).let { if (it.isFinite()) maxOf(1, it.toInt()) else 1 }

    val job: PlotterJob
        get() = PlotterJob(
            name = name.trim(),
            description = description.trim(),
            machineId = machineId,
            lines = designs.map { PlotterLine(it.materialId, it.color.trim(), parsed(it.width), parsed(it.height),
                parseNum(it.pieces).let { p -> if (p.isFinite()) maxOf(1, p.toInt()) else 1 }) },
            quantity = quantity,
            method = method,
            wastePct = parsed(waste),
            labor = parseNum(labor).takeIf { labor.isNotBlank() && it.isFinite() },
            extras = extras.filter { it.name.isNotBlank() || parsed(it.amount) != 0.0 }.map { Extra(it.name.trim(), parsed(it.amount)) },
            hours = parsed(hours),
            notes = notes.trim(),
        )

    /** null = todavía faltan las medidas (no es un error). */
    fun outcome(decimals: Int): PlotterOutcome? {
        if (ps.materials.isEmpty()) return null
        val sized = { d: DesignRow -> parsed(d.width) > 0 && parsed(d.height) > 0 }
        if (designs.none { parsed(it.width) > 0 || parsed(it.height) > 0 }) return null
        designs.forEachIndexed { i, d ->
            val n = if (designs.size > 1) " del diseño ${i + 1}" else ""
            if (ps.material(d.materialId) == null) return PlotterOutcome.Error("Elige el material$n.")
            if (!sized(d)) return if (designs.size == 1) null else PlotterOutcome.Error("Completa ancho y alto$n.")
        }
        return try {
            PlotterOutcome.Ok(plotterCalculate(job, ps, decimals))
        } catch (e: PlotterError) {
            PlotterOutcome.Error(e.message ?: "No se pudo calcular.")
        }
    }

    /** Presupuesto para el cliente (sin costos ni márgenes). */
    fun makeQuote(client: String, business: Settings): Quote? {
        val r = (outcome(business.cur.decimals) as? PlotterOutcome.Ok)?.r ?: return null
        val j = job
        val info = PlotterQuoteInfo(
            name = j.name,
            description = j.description,
            quantity = j.quantity,
            lines = r.lines.map { PlotterQuoteLine(it.material.name, it.line.color.ifBlank { it.material.color }, it.line.widthCm, it.line.heightCm, it.line.piecesPerUnit) },
        )
        return Quote(null, r.unitPrice, r.price, client, business, plotter = info)
    }

    // ---------- Catálogos ----------

    var materialDraft by mutableStateOf<MaterialDraft?>(null)
        private set
    var machineDraft by mutableStateOf<MachineDraft?>(null)
        private set

    fun editMaterial(m: PlotterMaterial?) { materialDraft = MaterialDraft(m, ps.categories.firstOrNull()?.id ?: "otro") }
    fun editMachine(m: PlotterMachine?) { machineDraft = MachineDraft(m) }
    fun closeEditor() { materialDraft = null; machineDraft = null }

    fun saveMaterial(m: PlotterMaterial) = update { s ->
        val exists = s.materials.any { it.id == m.id }
        s.copy(materials = if (exists) s.materials.map { if (it.id == m.id) m else it } else s.materials + m)
    }.also { designs.filter { it.materialId == null }.forEach { r -> selectMaterial(r, m.id) } }

    fun deleteMaterial(id: String) {
        update { s -> s.copy(materials = s.materials.filterNot { it.id == id }) }
        designs.filter { it.materialId == id }.forEach { r -> r.materialId = ps.materials.firstOrNull()?.id; r.color = ps.material(r.materialId)?.color ?: "" }
    }

    fun saveMachine(m: PlotterMachine) = update { s ->
        val exists = s.machines.any { it.id == m.id }
        s.copy(machines = if (exists) s.machines.map { if (it.id == m.id) m else it } else s.machines + m)
    }.also { if (machineId == null) machineId = m.id }

    fun deleteMachine(id: String) {
        update { s -> s.copy(machines = s.machines.filterNot { it.id == id }) }
        if (machineId == id) machineId = ps.machines.firstOrNull()?.id
    }

    fun setFactor(categoryId: String, factor: Double) =
        update { s -> s.copy(categories = s.categories.map { if (it.id == categoryId) it.copy(factor = factor) else it }) }
}
