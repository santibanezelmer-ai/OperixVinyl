// Guardado del plotter (catálogos y ajustes) en su propia clave. No toca "calc3d.settings.v1" (impresión 3D).

package cl.calculadora3d.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

private const val PREFS = "calc3d"
const val PLOTTER_KEY = "calc3d.plotter.v1"

private fun JSONObject.optDoubleOrNull(k: String): Double? = if (has(k) && !isNull(k)) optDouble(k).takeIf { it.isFinite() } else null

fun plotterToJson(s: PlotterSettings): String {
    val cats = JSONArray().apply { s.categories.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("factor", it.factor)) } }
    val mats = JSONArray().apply {
        s.materials.forEach {
            put(JSONObject().put("id", it.id).put("name", it.name).put("categoryId", it.categoryId).put("brand", it.brand).put("color", it.color)
                .put("widthCm", it.widthCm).put("lengthCm", it.lengthCm).put("price", it.price).put("supplier", it.supplier)
                .put("purchaseDate", it.purchaseDate).put("notes", it.notes))
        }
    }
    val machines = JSONArray().apply {
        s.machines.forEach {
            put(JSONObject().put("id", it.id).put("name", it.name)
                .put("maxMediaWidthCm", it.maxMediaWidthCm ?: JSONObject.NULL).put("cutWidthCm", it.cutWidthCm ?: JSONObject.NULL)
                .put("maxCutLengthCm", it.maxCutLengthCm ?: JSONObject.NULL).put("hourlyCost", it.hourlyCost).put("notes", it.notes))
        }
    }
    return JSONObject()
        .put("categories", cats).put("materials", mats).put("machines", machines)
        .put("electricityPerJob", s.electricityPerJob).put("pressPerJob", s.pressPerJob).put("otherPerJob", s.otherPerJob)
        .put("laborPerJob", s.laborPerJob).put("laborPerHour", s.laborPerHour)
        .put("marginPct", s.marginPct).put("minOrder", s.minOrder)
        .put("spacingCm", s.spacingCm).put("rollMarginCm", s.rollMarginCm).put("defaultWastePct", s.defaultWastePct)
        .toString()
}

fun plotterFromJson(raw: String?): PlotterSettings {
    val d = PlotterSettings()
    if (raw == null) return d
    return try {
        val o = JSONObject(raw)
        fun <T> list(key: String, def: List<T>, f: (JSONObject) -> T): List<T> {
            val a = o.optJSONArray(key) ?: return def
            return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { runCatching { f(it) }.getOrNull() } }
        }
        PlotterSettings(
            // Categorías nuevas de la app (p. ej. cinta de transferencia) se suman sin tocar las guardadas
            categories = list("categories", d.categories) { PlotterCategory(it.getString("id"), it.getString("name"), it.getDouble("factor")) }
                .let { saved -> saved + d.categories.filter { def -> saved.none { it.id == def.id } } },
            materials = list("materials", d.materials) {
                PlotterMaterial(it.getString("id"), it.getString("name"), it.getString("categoryId"), it.optString("brand"), it.optString("color"),
                    it.getDouble("widthCm"), it.getDouble("lengthCm"), it.getDouble("price"), it.optString("supplier"),
                    it.optString("purchaseDate"), it.optString("notes"))
            },
            machines = list("machines", d.machines) {
                PlotterMachine(it.getString("id"), it.getString("name"), it.optDoubleOrNull("maxMediaWidthCm"), it.optDoubleOrNull("cutWidthCm"),
                    it.optDoubleOrNull("maxCutLengthCm"), it.optDouble("hourlyCost", 0.0), it.optString("notes"))
            },
            electricityPerJob = o.optDouble("electricityPerJob", d.electricityPerJob),
            pressPerJob = o.optDouble("pressPerJob", d.pressPerJob),
            otherPerJob = o.optDouble("otherPerJob", d.otherPerJob),
            laborPerJob = o.optDouble("laborPerJob", d.laborPerJob),
            laborPerHour = o.optDouble("laborPerHour", d.laborPerHour),
            marginPct = o.optDouble("marginPct", d.marginPct),
            minOrder = o.optDouble("minOrder", d.minOrder),
            spacingCm = o.optDouble("spacingCm", d.spacingCm),
            rollMarginCm = o.optDouble("rollMarginCm", d.rollMarginCm),
            defaultWastePct = o.optDouble("defaultWastePct", d.defaultWastePct),
        )
    } catch (e: Exception) {
        d
    }
}

fun loadPlotter(ctx: Context): PlotterSettings =
    plotterFromJson(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PLOTTER_KEY, null))

fun savePlotter(ctx: Context, s: PlotterSettings) {
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PLOTTER_KEY, plotterToJson(s)).apply()
}
