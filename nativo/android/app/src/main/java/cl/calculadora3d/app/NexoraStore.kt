// Guardado en el teléfono: files/nexora/datos.json (escritura atómica + copia anterior) y respaldos automáticos.

package cl.calculadora3d.app

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LoadResult(val data: NexoraData, val notice: String? = null)

class NexoraStore(private val ctx: Context) {
    val dir = File(ctx.filesDir, "nexora").apply { mkdirs() }
    private val file = File(dir, "datos.json")
    private val bak = File(dir, "datos.json.bak")
    val backupsDir = File(dir, "respaldos").apply { mkdirs() }

    /** Carga los datos. Nunca borra un archivo que no se pudo leer: lo aparta con otro nombre. */
    fun load(now: Long, ids: () -> String): LoadResult {
        if (!file.exists() && !bak.exists()) {
            val d = dataFromLegacy(legacySettings(), loadPlotter(ctx), now, ids)
            save(d)
            return LoadResult(d)
        }
        readOrNull(file)?.let { return LoadResult(it) }
        val main = file.exists()
        if (main) file.renameTo(File(dir, "datos-ilegible-${stamp(now)}.json"))
        readOrNull(bak)?.let {
            save(it)
            return LoadResult(it, "Los datos se recuperaron de la copia anterior porque el archivo principal no se pudo leer.")
        }
        val latest = backupsDir.listFiles { f -> f.name.endsWith(".json") }?.maxByOrNull { it.lastModified() }
        latest?.let { f -> checkBackup(f.readText()).content?.let { c ->
            save(c.data)
            return LoadResult(c.data, "Los datos se recuperaron del respaldo automático ${f.name}.")
        } }
        val d = dataFromLegacy(legacySettings(), loadPlotter(ctx), now, ids)
        save(d)
        return LoadResult(d, "No se pudieron leer los datos guardados; se apartaron en la carpeta de la app para no perderlos.")
    }

    private fun readOrNull(f: File): NexoraData? =
        if (!f.exists()) null else try { dataFromJson(JSONObject(f.readText())) } catch (e: Exception) { null }

    /** Escribe en un temporal, lo sincroniza al disco y lo renombra. La versión anterior queda como .bak. */
    @Synchronized
    fun save(d: NexoraData) {
        val tmp = File(dir, "datos.json.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(dataToJson(d).toString().toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (file.exists()) file.copyTo(bak, overwrite = true)
        if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
    }

    private fun prefs() = ctx.getSharedPreferences("calc3d", Context.MODE_PRIVATE)

    fun legacyPrefs() = LegacyPrefs(prefs().getString("calc3d.settings.v1", null), prefs().getString(PLOTTER_KEY, null))

    fun writeLegacy(l: LegacyPrefs) {
        val e = prefs().edit()
        if (l.settings3d != null) e.putString("calc3d.settings.v1", l.settings3d)
        if (l.plotter != null) e.putString(PLOTTER_KEY, l.plotter)
        e.commit()
    }

    /** Solo la moneda importa para migrar (define el país sugerido del negocio). */
    private fun legacySettings(): Settings {
        val raw = legacyPrefs().settings3d ?: return Settings()
        return try { Settings(currency = JSONObject(raw).optString("currency", "CLP")) } catch (e: Exception) { Settings() }
    }

    fun backupText(d: NexoraData, now: Long) = makeBackup(d, legacyPrefs(), now)

    /** Un respaldo automático por día; se guardan los 10 más recientes. */
    fun autoBackup(d: NexoraData, now: Long) {
        val f = File(backupsDir, "auto-${day(now)}.json")
        if (f.exists()) return
        f.writeText(backupText(d, now))
        backupsDir.listFiles { x -> x.name.startsWith("auto-") }?.sortedByDescending { it.name }?.drop(10)?.forEach { it.delete() }
    }

    /** Copia de seguridad antes de restaurar otro respaldo. */
    fun safetyBackup(d: NexoraData, now: Long): File =
        File(backupsDir, "antes-de-restaurar-${stamp(now)}.json").apply { writeText(backupText(d, now)) }

    fun backups(): List<File> = backupsDir.listFiles { f -> f.name.endsWith(".json") }?.sortedByDescending { it.lastModified() } ?: emptyList()

    companion object {
        fun day(t: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(t))
        fun stamp(t: Long): String = SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.US).format(Date(t))
    }
}
