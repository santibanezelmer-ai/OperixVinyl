// Lectores de datos de impresión: MakerWorld (vía WebView), .3mf laminado y .gcode.

package cl.calculadora3d.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

data class FilamentUse(val type: String, val grams: Double, val color: String? = null)

/** Un perfil / placa importable */
data class PrintOption(
    val id: String,
    val title: String,
    val seconds: Double,
    val grams: Double,
    val filaments: List<FilamentUse>,
    val printer: String? = null, // nombre de impresora tal como viene (A1, P1S…)
)

enum class ImportSource { MAKERWORLD, THREE_MF, GCODE }

data class ImportResult(val source: ImportSource, val name: String, val options: List<PrintOption>)

class ImportException(message: String) : Exception(message)

private val IC = setOf(RegexOption.IGNORE_CASE)

/** Como parseFloat de JavaScript: lee el número al inicio del texto. */
fun parseFloatJS(s: String?): Double {
    if (s == null) return Double.NaN
    val m = Regex("""^\s*([+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?)""").find(s) ?: return Double.NaN
    return m.groupValues[1].toDoubleOrNull() ?: Double.NaN
}

private fun nums(s: String) = s.split(Regex("[,;]")).map { parseFloatJS(it) }.filter { !it.isNaN() }

// ---------- utilidades ----------

/** Convierte el tipo de filamento a uno de los materiales de la calculadora. */
fun toMaterial(type: String?): Material? {
    val t = (type ?: "").uppercase()
    if (t.contains("PETG") || t.contains("PET-G") || t == "PET") return Material.PETG
    if (t.contains("TPU") || t.contains("TPE") || t.contains("FLEX")) return Material.TPU
    if (t.contains("PLA")) return Material.PLA
    return null
}

/** Material principal (el de más gramos). */
fun mainFilament(f: List<FilamentUse>): FilamentUse? = f.sortedByDescending { it.grams }.firstOrNull()

/** Busca la impresora de la lista que coincide con el nombre ("A1", "A1 mini", "P1S"…). */
fun matchPrinter(name: String?): String? {
    if (name == null) return null
    val n = name.lowercase().replace(Regex("""bambu\s*lab\s*"""), "").replace(Regex("""\s+"""), " ").trim()
    return PRINTERS.firstOrNull { it.id != "custom" && it.name.lowercase().replace("bambu lab ", "") == n }?.id
}

/** "1d 2h 3m 4s", "2h 3m", "35m 10s", "01:02:03" → segundos */
fun parseDuration(s: String): Double {
    val str = s.trim()
    Regex("""^(\d+):(\d{1,2}):(\d{1,2})$""").find(str)?.let { m ->
        val (h, mi, se) = m.destructured
        return h.toDouble() * 3600 + mi.toDouble() * 60 + se.toDouble()
    }
    val units = mapOf("d" to 86400.0, "h" to 3600.0, "m" to 60.0, "s" to 1.0)
    var total = 0.0
    var found = false
    for (m in Regex("""(\d+(?:\.\d+)?)\s*([dhms])""", IC).findAll(str)) {
        found = true
        total += m.groupValues[1].toDouble() * units.getValue(m.groupValues[2].lowercase())
    }
    return if (found) jsRound(total) else Double.NaN
}

// ---------- MakerWorld ----------

data class MakerWorldLink(val url: String, val profileId: String?)

/** Acepta enlaces de MakerWorld (con o sin idioma, con #profileId=…) */
fun makerWorldModelUrl(input: String): MakerWorldLink? {
    val m = Regex("""https?://(?:www\.)?makerworld\.com(?:\.cn)?/(?:[a-z]{2}(?:-[a-z]{2})?/)?models/(\d+)[^\s#]*(?:#profileId-?=?(\d+))?""", IC)
        .find(input) ?: return null
    return MakerWorldLink("https://makerworld.com/en/models/${m.groupValues[1]}", m.groupValues[2].ifEmpty { null })
}

/** Script que se inyecta en el WebView: espera __NEXT_DATA__ y envía los perfiles. */
const val MAKERWORLD_INJECT = """
(function () {
  if (window.__calc3d) return; window.__calc3d = true;
  var tries = 0;
  function send(o) { Calc3D.postMessage(JSON.stringify(o)); }
  function attempt() {
    tries++;
    try {
      var el = document.getElementById('__NEXT_DATA__');
      if (el) {
        var d = JSON.parse(el.textContent);
        var des = d && d.props && d.props.pageProps && d.props.pageProps.design;
        if (des && des.instances) {
          send({ ok: true, title: des.title, instances: des.instances.map(function (i) {
            var mi = (i.extention && i.extention.modelInfo) || {};
            return { id: i.id, title: i.title, prediction: i.prediction, weight: i.weight, isDefault: i.isDefault,
              filaments: i.instanceFilaments || [], printer: mi.compatibility && mi.compatibility.devProductName };
          }) });
          return;
        }
      }
    } catch (e) { send({ ok: false, error: String(e) }); return; }
    if (tries < 40) setTimeout(attempt, 500);
    else send({ ok: false, error: 'not_found' });
  }
  attempt();
})();
"""

private fun JSONObject.num(key: String): Double = when (val v = opt(key)) {
    is Number -> v.toDouble()
    is String -> parseFloatJS(v)
    else -> Double.NaN
}

private fun JSONObject.str(key: String): String? = when (val v = opt(key)) {
    null, JSONObject.NULL -> null
    else -> v.toString()
}

fun parseMakerWorldMessage(raw: String): ImportResult {
    val msg = try { JSONObject(raw) } catch (e: Exception) { throw ImportException("Respuesta inválida de MakerWorld.") }
    if (!msg.optBoolean("ok")) {
        val err = msg.str("error") ?: "error"
        throw ImportException(if (err == "not_found") "No encontré perfiles de impresión en esa página." else err)
    }
    val arr = msg.optJSONArray("instances") ?: JSONArray()
    val instances = (0 until arr.length()).map { arr.getJSONObject(it) }
    val options = instances
        .filter { it.num("prediction") > 0 && it.num("weight") > 0 }
        .sortedByDescending { if (it.optBoolean("isDefault")) 1 else 0 }
        .map { i ->
            val id = i.str("id") ?: ""
            val fa = i.optJSONArray("filaments") ?: JSONArray()
            PrintOption(
                id = id,
                title = i.str("title")?.ifEmpty { null } ?: "Perfil $id",
                seconds = i.num("prediction"),
                grams = i.num("weight"),
                filaments = (0 until fa.length()).map { fa.getJSONObject(it) }.map { f ->
                    FilamentUse(f.str("type") ?: "", f.num("usedG").let { if (it.isNaN()) 0.0 else it }, f.str("color"))
                },
                printer = i.str("printer"),
            )
        }
    if (options.isEmpty()) throw ImportException("El modelo no tiene perfiles con tiempo y gramos.")
    return ImportResult(ImportSource.MAKERWORLD, msg.str("title")?.ifEmpty { null } ?: "Modelo de MakerWorld", options)
}

// ---------- .3mf (Bambu Studio / OrcaSlicer) ----------

private fun attr(tag: String, name: String) = Regex("""\b$name="([^"]*)"""").find(tag)?.groupValues?.get(1)

private fun meta(block: String, key: String) =
    Regex("""<metadata[^>]*key="$key"[^>]*value="([^"]*)"""").find(block)?.groupValues?.get(1)

private val WANTED = Regex("""^Metadata/(slice_info\.config|project_settings\.config|plate_\d+\.gcode)$""", IC)

fun parse3mf(bytes: ByteArray, fileName: String): ImportResult {
    val files = LinkedHashMap<String, ByteArray>()
    try {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var any = false
            while (true) {
                val e = zip.nextEntry ?: break
                any = true
                if (WANTED.matches(e.name)) files[e.name] = zip.readBytes()
            }
            if (!any) throw ImportException("")
        }
    } catch (e: Exception) {
        throw ImportException("El archivo no es un .3mf válido.")
    }
    fun key(re: Regex) = files.keys.firstOrNull { re.containsMatchIn(it) }
    val sliceKey = key(Regex("""slice_info\.config$""", IC))
    val settingsKey = key(Regex("""project_settings\.config$""", IC))
    var printer: String? = null
    if (settingsKey != null) {
        try {
            printer = JSONObject(String(files.getValue(settingsKey))).str("printer_model")?.ifEmpty { null }
        } catch (_: Exception) {}
    }

    val options = mutableListOf<PrintOption>()
    if (sliceKey != null) {
        val xml = String(files.getValue(sliceKey))
        for (m in Regex("""<plate>([\s\S]*?)</plate>""").findAll(xml)) {
            val block = m.groupValues[1]
            val seconds = parseFloatJS(meta(block, "prediction"))
            val filaments = Regex("""<filament\b[^>]*/?>""").findAll(block).map { t ->
                val tag = t.value
                FilamentUse(attr(tag, "type") ?: "", parseFloatJS(attr(tag, "used_g") ?: "0"), attr(tag, "color"))
            }.toList()
            var grams = parseFloatJS(meta(block, "weight"))
            if (!(grams > 0)) grams = filaments.sumOf { it.grams }
            if (!(seconds > 0) || !(grams > 0)) continue
            val idx = meta(block, "index") ?: (options.size + 1).toString()
            options += PrintOption("plate-$idx", "Placa $idx", seconds, grams, filaments, printer)
        }
    }
    // Sin slice_info: probar con el G-code embebido (archivos .gcode.3mf)
    if (options.isEmpty()) {
        for (k in files.keys.filter { Regex("""plate_\d+\.gcode$""", IC).containsMatchIn(it) }.sorted()) {
            val g = parseGcode(String(files.getValue(k))) ?: continue
            val n = Regex("""plate_(\d+)""", IC).find(k)?.groupValues?.get(1)
            options += PrintOption(k, "Placa $n", g.seconds, g.grams, g.filaments, g.printer ?: printer)
        }
    }
    if (options.isEmpty()) {
        throw ImportException("Este .3mf no está laminado. Ábrelo en Bambu Studio u OrcaSlicer, pulsa \"Laminar placa\" y guarda el proyecto.")
    }
    if (options.size > 1) {
        options.add(0, PrintOption("all", "Todas las placas (${options.size})", options.sumOf { it.seconds },
            options.sumOf { it.grams }, options.flatMap { it.filaments }, printer))
    }
    return ImportResult(ImportSource.THREE_MF, fileName.replace(Regex("""\.(gcode\.)?3mf$""", IC), ""), options)
}

// ---------- .gcode (Bambu Studio, OrcaSlicer, PrusaSlicer, Cura) ----------

data class GcodeData(val seconds: Double, val grams: Double, val filaments: List<FilamentUse>, val printer: String?)

/** Lee los comentarios del G-code. Basta con el inicio y el final del archivo. */
fun parseGcode(text: String): GcodeData? {
    fun get(p: String, ic: Boolean = true) =
        (if (ic) Regex(p, IC) else Regex(p)).find(text)?.groupValues?.get(1)

    // Tiempo
    var seconds = Double.NaN
    val timeStr = get(""";\s*total estimated time:\s*([^;\n]+)""") // Bambu
        ?: get(""";\s*estimated printing time \(normal mode\)\s*=\s*([^\n]+)""") // Orca / Prusa
        ?: get(""";\s*estimated printing time\s*=\s*([^\n]+)""")
    if (timeStr != null) seconds = parseDuration(timeStr)
    if (seconds.isNaN()) get(""";TIME:(\d+)""", ic = false)?.let { seconds = it.toDouble() } // Cura

    // Gramos
    var grams = Double.NaN
    val total = get(""";\s*total filament weight \[g\]\s*[:=]\s*([\d.]+)""") ?: get(""";\s*total filament used \[g\]\s*[:=]\s*([\d.]+)""")
    val perFilament = get(""";\s*filament used \[g\]\s*[:=]\s*([^\n]+)""")
    val perList = perFilament?.let { nums(it) } ?: emptyList()
    if (total != null) grams = parseFloatJS(total) else if (perList.isNotEmpty()) grams = perList.sum()
    if (grams.isNaN()) {
        // Cura: ;Filament used: 1.23456m → gramos aprox. con PLA 1,75 mm (1 m ≈ 2,98 g)
        get(""";Filament used:\s*([\d.]+)m""")?.let { grams = jsRound(parseFloatJS(it) * 2.98 * 10) / 10 }
    }
    if (!(seconds > 0) || !(grams > 0)) return null

    val types = (get(""";\s*filament_type\s*=\s*([^\n]+)""") ?: get(""";\s*filament_type:\s*([^\n]+)""") ?: "")
        .split(Regex("[;,]")).map { it.trim() }.filter { it.isNotEmpty() }
    val filaments = if (perList.isNotEmpty())
        perList.mapIndexed { i, g -> FilamentUse(types.getOrNull(i) ?: types.firstOrNull() ?: "", g) }
    else listOf(FilamentUse(types.firstOrNull() ?: "", grams))
    val printer = get(""";\s*printer_model\s*=\s*([^\n]+)""")?.trim()
    return GcodeData(seconds, jsRound(grams * 100) / 100, filaments.filter { it.grams > 0 }, printer)
}

fun gcodeResult(text: String, fileName: String): ImportResult {
    val g = parseGcode(text)
        ?: throw ImportException("No encontré el tiempo ni los gramos en ese G-code. ¿Viene de Bambu Studio, OrcaSlicer, PrusaSlicer o Cura?")
    return ImportResult(ImportSource.GCODE, fileName.replace(Regex("""\.(bgcode|gcode|gco|g)$""", IC), ""),
        listOf(PrintOption("gcode", "G-code", g.seconds, g.grams, g.filaments, g.printer)))
}
