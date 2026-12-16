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

    // Trabajo en curso (no se guarda)
    var name by mutableStateOf("")
    var description by mutableStateOf("")
    var machineId by mutableStateOf<String?>(ps.machines.firstOrNull()?.id)
    var materialId by mutableStateOf<String?>(ps.materials.firstOrNull()?.id)
    var color by mutableStateOf(ps.materials.firstOrNull()?.color ?: "")
    var width by mutableStateOf("")
    var height by mutableStateOf("")
    var qty by mutableStateOf("1")
    var method by mutableStateOf(PlotterMethod.SURFACE)
    var waste by mutableStateOf(num(ps.defaultWastePct))
    /** Vacío = la mano de obra por trabajo de los ajustes. */
    var labor by mutableStateOf("")
    val extras = mutableStateListOf<ExtraRow>()
    var hours by mutableStateOf("")
    var notes by mutableStateOf("")

    fun selectMaterial(id: String) {
        materialId = id
        color = ps.material(id)?.color ?: ""
    }

    private fun parsed(t: String): Double = parseNum(t).let { if (it.isFinite()) it else 0.0 }

    val quantity: Int get() = parseNum(qty).let { if (it.isFinite()) maxOf(1, it.toInt()) else 1 }

    val job: PlotterJob
        get() = PlotterJob(
            name = name.trim(),
            description = description.trim(),
            machineId = machineId,
            lines = listOf(PlotterLine(materialId, color.trim(), parsed(width), parsed(height))),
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
        if (ps.material(materialId) == null) return if (ps.materials.isEmpty()) null else PlotterOutcome.Error("Elige un material.")
        if (!(parsed(width) > 0) || !(parsed(height) > 0)) return null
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
    }.also { if (materialId == null || materialId == m.id) selectMaterial(m.id) }

    fun deleteMaterial(id: String) {
        update { s -> s.copy(materials = s.materials.filterNot { it.id == id }) }
        if (materialId == id) ps.materials.firstOrNull()?.let { selectMaterial(it.id) } ?: run { materialId = null; color = "" }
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
