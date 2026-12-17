package cl.calculadora3d.app

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.floor
import kotlin.math.max

/** Datos importados, listos para la calculadora. */
data class ApplyData(
    val name: String,
    val grams: Double,
    val hours: Double,
    val material: Material,
    val mix: List<MixPart>?,
    val printerId: String?,
    val notes: List<String>,
)

fun fmtTime(sec: Double): String {
    val h = floor(sec / 3600).toInt()
    val m = jsRound((sec % 3600) / 60).toInt()
    return if (h > 0) "$h h $m min" else "$m min"
}

/** Convierte un perfil importado en datos para la calculadora. */
fun toApply(res: ImportResult, opt: PrintOption, current: Material): ApplyData {
    val notes = mutableListOf<String>()
    val byMat = LinkedHashMap<Material, Double>()
    val unknown = LinkedHashSet<String>()
    for (f in opt.filaments) {
        val m = toMaterial(f.type)
        if (m != null) byMat[m] = (byMat[m] ?: 0.0) + f.grams
        else if (f.type.isNotEmpty()) unknown += f.type
    }
    val main = toMaterial(mainFilament(opt.filaments)?.type) ?: current
    // gramos de materiales desconocidos → se cobran como el material principal
    val known = byMat.values.sum()
    if (opt.grams - known > 0.05) byMat[main] = (byMat[main] ?: 0.0) + (opt.grams - known)
    val mix = byMat.map { (m, g) -> MixPart(m, jsRound(g * 100) / 100) }
    if (unknown.isNotEmpty()) notes += "${unknown.joinToString(", ")} no está en la lista: se calculó con el \$/g de $main."
    if (mix.size > 1) notes += "Mezcla de materiales: ${mix.joinToString(" + ") { "${it.material} ${num(it.grams)} g" }}."
    val printerId = matchPrinter(opt.printer)
    if (opt.printer != null && printerId == null) notes += "Perfil hecho para ${opt.printer}: el tiempo puede variar en tu impresora."
    return ApplyData(
        name = res.name + if (res.options.size > 1) " — ${opt.title}" else "",
        grams = jsRound(opt.grams * 100) / 100,
        hours = jsRound(opt.seconds / 3600 * 100) / 100,
        material = main,
        mix = if (mix.size > 1) mix else null,
        printerId = printerId,
        notes = notes,
    )
}

// ---------- Guardado de la configuración ----------

private const val PREFS = "calc3d"
private const val KEY = "calc3d.settings.v1"

private fun loadSettings(ctx: Context): Settings {
    val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return Settings()
    return try {
        val o = JSONObject(raw)
        val d = Settings()
        val ppg = o.optJSONObject("pricePerGram")
        Settings(
            pricePerGram = Material.entries.associateWith { ppg?.optDouble(it.name, d.price(it)) ?: d.price(it) },
            printerId = o.optString("printerId", d.printerId),
            depreciation = o.optDouble("depreciation", d.depreciation),
            electricity = o.optDouble("electricity", d.electricity),
            nozzleWear = o.optDouble("nozzleWear", d.nozzleWear),
            multiplier = o.optDouble("multiplier", d.multiplier),
            minOrder = o.optDouble("minOrder", d.minOrder),
            wholesaleLow = o.optDouble("wholesaleLow", d.wholesaleLow),
            wholesaleHigh = o.optDouble("wholesaleHigh", d.wholesaleHigh),
            currency = o.optString("currency", d.currency).let { c -> if (CURRENCIES.any { it.code == c }) c else d.currency },
            businessName = o.optString("businessName", ""),
            logo = o.optString("logo", "").ifEmpty { null }?.let { Base64.decode(it, Base64.DEFAULT) },
            taxId = o.optString("taxId", ""),
            phone = o.optString("phone", ""),
            email = o.optString("email", ""),
            address = o.optString("address", ""),
            validityDays = o.optInt("validityDays", d.validityDays),
            notes = o.optString("notes", ""),
        )
    } catch (e: Exception) {
        Settings()
    }
}

private fun saveSettings(ctx: Context, s: Settings) {
    val o = JSONObject()
        .put("pricePerGram", JSONObject(s.pricePerGram.mapKeys { it.key.name }))
        .put("printerId", s.printerId)
        .put("depreciation", s.depreciation)
        .put("electricity", s.electricity)
        .put("nozzleWear", s.nozzleWear)
        .put("multiplier", s.multiplier)
        .put("minOrder", s.minOrder)
        .put("wholesaleLow", s.wholesaleLow)
        .put("wholesaleHigh", s.wholesaleHigh)
        .put("currency", s.currency)
        .put("businessName", s.businessName)
        .put("logo", s.logo?.let { Base64.encodeToString(it, Base64.NO_WRAP) } ?: "")
        .put("taxId", s.taxId)
        .put("phone", s.phone)
        .put("email", s.email)
        .put("address", s.address)
        .put("validityDays", s.validityDays)
        .put("notes", s.notes)
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, o.toString()).apply()
}

// ---------- Estado de la pantalla ----------

/** Secciones de la barra inferior. */
enum class Tab(val label: String) { HOME("Inicio"), CALC("Cotizar"), QUOTES("Presupuestos"), INVENTORY("Inventario"), MORE("Más") }

/** Proceso productivo que se cotiza. Cada uno tiene su formulario y su motor de cálculo. */
enum class Process(val label: String) { PRINT3D("Impresión 3D"), PLOTTER("Plotter de corte") }

class CalculatorViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    // Sección visible (sobrevive a la rotación y a que Android cierre la app en segundo plano)
    var tab by mutableStateOf(saved.get<Tab>("tab") ?: Tab.HOME)
        private set

    fun open(t: Tab) {
        tab = t
        saved["tab"] = t
    }

    // Proceso elegido en Cotizar, Presupuestos y Costos
    var process by mutableStateOf(saved.get<Process>("process") ?: Process.PRINT3D)
        private set

    fun choose(p: Process) {
        process = p
        saved["process"] = p
    }

    // Pieza (no se guarda)
    var name by mutableStateOf("")
    var grams by mutableStateOf("")
    var hours by mutableStateOf("")
    var qty by mutableStateOf("1")
    var material by mutableStateOf(Material.PLA)
        private set
    var mix by mutableStateOf<List<MixPart>?>(null)
        private set
    var finalPrice by mutableStateOf("")
    var client by mutableStateOf("")

    // Configuración del taller (se guarda en el teléfono)
    var s by mutableStateOf(loadSettings(app))
        private set

    fun update(f: (Settings) -> Settings) {
        s = f(s)
        saveSettings(getApplication(), s)
    }

    /** Vuelve a leer los ajustes guardados (después de restaurar un respaldo). */
    fun reloadSettings() { s = loadSettings(getApplication()) }

    val piece: Piece
        get() {
            val q = parseNum(qty)
            return Piece(name.trim(), parseNum(grams), parseNum(hours),
                if (q.isFinite()) max(1, floor(q).toInt()) else 1, material, mix)
        }

    val result: CalcResult? get() = calculate(piece, s)

    /** Lo que verá el cliente: total y precio por unidad. */
    val quote: Pair<Double, Double>?
        get() {
            val r = result ?: return null
            if (!r.wholesale) return r.total to r.unitPrice
            val d = s.cur.decimals
            val total = roundMoney(parseNum(finalPrice), d)
            if (!(total > 0)) return null
            return total to roundMoney(total / piece.qty, d)
        }

    // En mayorista, el precio final parte en el extremo bajo del rango, solo cuando ese rango cambia
    // (así no se pierde lo que el usuario escribió al cambiar de sección o girar el teléfono).
    private var lastWholesaleLow: Double? = null

    fun syncWholesale(low: Double?) {
        if (low != null && low != lastWholesaleLow) finalPrice = num(low)
        lastWholesaleLow = low
    }

    fun makeQuote(): Quote? = quote?.let { (total, unit) -> Quote(piece, unit, total, client, s) }

    fun selectPrinter(id: String) {
        val p = PRINTERS.firstOrNull { it.id == id } ?: return
        // La depreciación precargada está en pesos chilenos: en otra moneda solo se marca la impresora
        update { if (it.printerPresets) it.copy(printerId = p.id, depreciation = p.depreciation) else it.copy(printerId = p.id) }
    }

    fun selectMaterial(m: Material) {
        material = m
        mix = null
    }

    fun apply(d: ApplyData) {
        name = d.name
        grams = num(d.grams)
        hours = num(d.hours)
        material = d.material
        mix = d.mix
        d.printerId?.let { selectPrinter(it) }
    }

    /** Vuelve costos y márgenes a los valores por defecto; conserva moneda y datos del negocio. */
    fun resetCosts() = update {
        Settings(currency = it.currency, businessName = it.businessName, logo = it.logo, taxId = it.taxId, phone = it.phone,
            email = it.email, address = it.address, validityDays = it.validityDays, notes = it.notes)
    }

    // ---------- Importar ----------

    var link by mutableStateOf("")
    var loadingUrl by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var importError by mutableStateOf<String?>(null)
        private set
    var importResult by mutableStateOf<ImportResult?>(null)
        private set
    var selected by mutableStateOf<String?>(null)
        private set
    var notes by mutableStateOf<List<String>>(emptyList())
        private set
    private var wantedProfile: String? = null
    private var timeout: Job? = null

    fun applyOption(res: ImportResult, opt: PrintOption) {
        selected = opt.id
        val d = toApply(res, opt, material)
        notes = d.notes
        apply(d)
    }

    private fun show(res: ImportResult, preferId: String? = null) {
        importResult = res
        importError = null
        applyOption(res, res.options.firstOrNull { it.id == preferId } ?: res.options.first())
    }

    fun fail(e: Throwable) {
        timeout?.cancel()
        importError = e.message ?: e.toString()
        busy = false
        loadingUrl = null
    }

    fun readLink(text: String) {
        val mw = makerWorldModelUrl(text)
        if (mw == null) {
            importError = "Pega un enlace de un modelo de MakerWorld (makerworld.com/…/models/…). Para otros sitios, lamina el modelo e importa el .3mf o .gcode."
            return
        }
        importError = null
        importResult = null
        busy = true
        wantedProfile = mw.profileId
        loadingUrl = mw.url
        timeout?.cancel()
        timeout = viewModelScope.launch {
            delay(30_000)
            fail(ImportException("MakerWorld no respondió. Revisa tu conexión e inténtalo de nuevo."))
        }
    }

    fun onMakerWorldMessage(data: String) {
        timeout?.cancel()
        loadingUrl = null
        busy = false
        try { show(parseMakerWorldMessage(data), wantedProfile) } catch (e: Exception) { fail(e) }
    }

    fun importFile(uri: Uri) {
        importError = null
        busy = true
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) { importFromUri(getApplication(), uri) }
                busy = false
                show(res)
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    /** Texto compartido con "Compartir → Calculadora 3D". */
    fun handleSharedText(text: String) {
        if (makerWorldModelUrl(text) != null) {
            link = text
            readLink(text)
        } else {
            importError = "Lo que compartiste no es un modelo de MakerWorld ni un archivo .3mf/.gcode."
        }
    }
}
